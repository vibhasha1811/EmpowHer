package com.example.woshield;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

/**
 * Manages:
 * - Exponential backoff retries (2s -> 64s) for encrypted queued alerts when cloud/SMS fails.
 * - 60-second contact escalation: Level 1 -> Level 2 -> National Emergency 112 until acknowledged.
 */
public class AlertEscalationService extends Service {

    public static final String ACTION_START_ALERT = "com.example.woshield.ACTION_START_ALERT";
    public static final String ACTION_RETRY_ALERT = "com.example.woshield.ACTION_RETRY_ALERT";
    public static final String ACTION_CANCEL_ALERT = "com.example.woshield.ACTION_CANCEL_ALERT";
    public static final String EXTRA_ALERT_ID = "extra_alert_id";
    public static final String CHANNEL_ID = "AlertEscalationChannel";

    private static final String TAG = "AlertEscalationService";
    private static final int NOTIFICATION_ID = 202;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String activeAlertId;
    private Runnable retryRunnable;
    private Runnable escalationRunnable;
    private DatabaseReference ackRef;
    private ValueEventListener ackListener;

    public static void startForAlert(Context context, String alertId) {
        if (context == null || alertId == null) return;
        Intent intent = new Intent(context, AlertEscalationService.class);
        intent.setAction(ACTION_START_ALERT);
        intent.putExtra(EXTRA_ALERT_ID, alertId);
        context.startService(intent);
    }

    public static void scheduleRetry(Context context, String alertId) {
        if (context == null || alertId == null) return;
        Intent intent = new Intent(context, AlertEscalationService.class);
        intent.setAction(ACTION_RETRY_ALERT);
        intent.putExtra(EXTRA_ALERT_ID, alertId);
        context.startService(intent);
    }

    public static void cancelActiveAlert(Context context, String alertId) {
        if (context == null) return;
        Intent intent = new Intent(context, AlertEscalationService.class);
        intent.setAction(ACTION_CANCEL_ALERT);
        if (alertId != null) {
            intent.putExtra(EXTRA_ALERT_ID, alertId);
        }
        context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        String alertId = intent.getStringExtra(EXTRA_ALERT_ID);

        if (ACTION_CANCEL_ALERT.equals(action)) {
            handleCancel(alertId);
            return START_NOT_STICKY;
        }

        if (alertId == null) {
            alertId = ReliableAlertDispatcher.getLatestAlertId(this);
        }
        if (alertId == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        activeAlertId = alertId;
        EmergencyAlertRecord record = EncryptedAlertQueue.loadById(this, activeAlertId);
        if (record == null || record.acknowledged) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_RETRY_ALERT.equals(action)) {
            scheduleNextRetry(record);
        } else {
            postStatusNotification("SOS Alert Active (Level " + record.escalationLevel + ")",
                    "Awaiting contact confirmation. Escalates every 60s.");
            watchAcknowledgment(record);
            if (!record.cloudSynced || !record.smsDispatched) {
                scheduleNextRetry(record);
            }
            scheduleNextEscalation(record);
        }
        return START_STICKY;
    }

    private void watchAcknowledgment(EmergencyAlertRecord record) {
        clearAckListener();
        if (record.ackToken == null) return;
        ackRef = FirebaseDatabase.getInstance().getReference("AlertTokens").child(record.ackToken);
        ackListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean acknowledged = snapshot.child("acknowledged").getValue(Boolean.class);
                if (Boolean.TRUE.equals(acknowledged)) {
                    String ackBy = snapshot.child("acknowledgedBy").getValue(String.class);
                    onAlertAcknowledged(record, ackBy);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Ack listener cancelled: " + error.getMessage());
            }
        };
        ackRef.addValueEventListener(ackListener);
    }

    private void onAlertAcknowledged(EmergencyAlertRecord record, @Nullable String acknowledgedBy) {
        Log.d(TAG, "Alert acknowledged by " + acknowledgedBy + " — stopping escalation & retries");
        handler.removeCallbacksAndMessages(null);
        clearAckListener();
        record.acknowledged = true;
        EncryptedAlertQueue.saveEncrypted(this, record);

        String label = (acknowledgedBy != null && !acknowledgedBy.trim().isEmpty())
                ? acknowledgedBy
                : "trusted contact";
        postStatusNotification("Help Confirmed", "Alert acknowledged by " + label + ".");
        Toast.makeText(getApplicationContext(), "Help confirmed by " + label + "!", Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void scheduleNextRetry(EmergencyAlertRecord record) {
        if (retryRunnable != null) {
            handler.removeCallbacks(retryRunnable);
        }
        if (record.acknowledged || !AlertRetryPolicy.shouldRetry(record.retryAttempt)) {
            return;
        }
        long delayMs = AlertRetryPolicy.getBackoffDelayMs(record.retryAttempt);
        record.nextRetryAtMs = System.currentTimeMillis() + delayMs;
        EncryptedAlertQueue.saveEncrypted(this, record);

        Log.d(TAG, "Scheduling retry #" + (record.retryAttempt + 1) + " in " + (delayMs / 1000) + "s");
        retryRunnable = () -> performRetry(record.alertId);
        handler.postDelayed(retryRunnable, delayMs);
    }

    private void performRetry(String alertId) {
        EmergencyAlertRecord current = EncryptedAlertQueue.loadById(this, alertId);
        if (current == null || current.acknowledged) {
            return;
        }
        current.retryAttempt++;
        EncryptedAlertQueue.saveEncrypted(this, current);

        if (!current.cloudSynced && ReliableAlertDispatcher.isInternetAvailable(this)) {
            ReliableAlertDispatcher.writeAlertToFirebase(current, success -> {
                if (success) {
                    current.cloudSynced = true;
                    EncryptedAlertQueue.saveEncrypted(this, current);
                    Log.d(TAG, "Retry cloud sync succeeded on attempt " + current.retryAttempt);
                } else if (AlertRetryPolicy.shouldRetry(current.retryAttempt)) {
                    scheduleNextRetry(current);
                }
            });
        } else if (!current.smsDispatched) {
            SmsHelper.SmsDispatchResult res = ReliableAlertDispatcher.sendTierSms(this, current, current.escalationLevel);
            current.smsDispatched = res.hasQueuedAny();
            EncryptedAlertQueue.saveEncrypted(this, current);
            if (!current.smsDispatched && AlertRetryPolicy.shouldRetry(current.retryAttempt)) {
                scheduleNextRetry(current);
            }
        } else if (!current.cloudSynced && AlertRetryPolicy.shouldRetry(current.retryAttempt)) {
            scheduleNextRetry(current);
        }
    }

    private void scheduleNextEscalation(EmergencyAlertRecord record) {
        if (escalationRunnable != null) {
            handler.removeCallbacks(escalationRunnable);
        }
        if (record.acknowledged || record.escalationLevel >= EscalationPlan.LEVEL_EMERGENCY_112) {
            return;
        }
        escalationRunnable = () -> escalateAlert(record.alertId);
        handler.postDelayed(escalationRunnable, EscalationPlan.ESCALATION_INTERVAL_MS);
    }

    private void escalateAlert(String alertId) {
        EmergencyAlertRecord current = EncryptedAlertQueue.loadById(this, alertId);
        if (current == null || current.acknowledged) {
            return;
        }

        int nextLevel = current.escalationLevel == EscalationPlan.LEVEL_PRIMARY
                ? EscalationPlan.LEVEL_SECONDARY
                : EscalationPlan.LEVEL_EMERGENCY_112;
        current.escalationLevel = nextLevel;
        EncryptedAlertQueue.saveEncrypted(this, current);

        if (current.ackToken != null) {
            FirebaseDatabase.getInstance().getReference("AlertTokens")
                    .child(current.ackToken)
                    .child("escalationLevel")
                    .setValue(nextLevel);
        }

        if (nextLevel == EscalationPlan.LEVEL_SECONDARY) {
            Log.w(TAG, "No reply in 60s — escalating to Level 2 contacts");
            postStatusNotification("SOS Escalated to Level 2",
                    "No confirmation in 60s. Alerting backup contacts.");
            ReliableAlertDispatcher.sendTierSms(this, current, EscalationPlan.LEVEL_SECONDARY);
            scheduleNextEscalation(current);
        } else {
            Log.w(TAG, "No reply after Level 2 — escalating to National Emergency 112");
            postStatusNotification("CRITICAL: Escalating to 112",
                    "No contact confirmed. Tap to call 112 immediately.");
            logEscalation112(current);
            launch112Dialer();
        }
    }

    private void logEscalation112(EmergencyAlertRecord record) {
        SOSLog log = new SOSLog(
                String.valueOf(System.currentTimeMillis()),
                "ESCALATED TO 112 (Unconfirmed after 120s)",
                record.latitude,
                record.longitude,
                record.audioUrl != null ? record.audioUrl : ""
        );
        FirebaseDatabase.getInstance().getReference("emergency_logs").push().setValue(log);
    }

    private void launch112Dialer() {
        try {
            Intent dialIntent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"));
            dialIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(dialIntent);
        } catch (Exception e) {
            Log.e(TAG, "Unable to launch 112 dialer: " + e.getMessage());
        }
    }

    private void handleCancel(@Nullable String alertId) {
        String targetId = alertId != null ? alertId : activeAlertId;
        handler.removeCallbacksAndMessages(null);
        clearAckListener();

        if (targetId != null) {
            EmergencyAlertRecord record = EncryptedAlertQueue.loadById(this, targetId);
            if (record != null && record.ackToken != null) {
                Map<String, Object> ackUpdates = new HashMap<>();
                ackUpdates.put("acknowledged", true);
                ackUpdates.put("used", true);
                ackUpdates.put("acknowledgedAt", System.currentTimeMillis());
                ackUpdates.put("acknowledgedBy", "User Safe Cancel");
                FirebaseDatabase.getInstance().getReference("AlertTokens")
                        .child(record.ackToken)
                        .updateChildren(ackUpdates);
            }
            EncryptedAlertQueue.remove(this, targetId);
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID);
        }
        stopSelf();
    }

    private void postStatusNotification(String title, String body) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent statusIntent = new Intent(this, AlertStatusActivity.class);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(this, 10, statusIntent, piFlags);

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .build();
        nm.notify(NOTIFICATION_ID, notification);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        "Emergency Alert & Escalation",
                        NotificationManager.IMPORTANCE_HIGH
                );
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void clearAckListener() {
        if (ackRef != null && ackListener != null) {
            ackRef.removeEventListener(ackListener);
        }
        ackRef = null;
        ackListener = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        clearAckListener();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
