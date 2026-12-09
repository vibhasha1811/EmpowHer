package com.example.woshield;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates Pillar 1 & 2 alert dispatch:
 * 1. Saves alert encrypted locally (AES-256) BEFORE sending.
 * 2. Checks internet; attempts cloud dispatch first with 4s timeout, or switches immediately to SMS failover.
 * 3. Generates a one-time secure confirmation token and hands off 2s->64s retry & 60s->112 escalation.
 */
public final class ReliableAlertDispatcher {

    private static final String TAG = "ReliableAlertDispatcher";
    private static final String STATE_PREFS = "woshield_alert_state";
    private static final String KEY_LATEST_ALERT_ID = "latest_alert_id";
    private static final String KEY_LATEST_ACK_TOKEN = "latest_ack_token";
    private static final long CLOUD_TIMEOUT_MS = 4000L;

    public interface DispatchCallback {
        void onDispatched(EmergencyAlertRecord record, SmsHelper.SmsDispatchResult smsResult, boolean usedSmsFailover);
    }

    private ReliableAlertDispatcher() {
    }

    public static boolean isInternetAvailable(Context context) {
        if (context == null) {
            return false;
        }
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network activeNetwork = cm.getActiveNetwork();
            if (activeNetwork == null) {
                return false;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(activeNetwork);
            return caps != null
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        android.net.NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    public static String generateSecureToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static void dispatchEmergencyAlert(
            Context context,
            String header,
            String reason,
            String details,
            double latitude,
            double longitude,
            boolean hasLocation,
            @Nullable String audioUrl,
            @Nullable DispatchCallback callback) {
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        long now = System.currentTimeMillis();

        EmergencyAlertRecord record = new EmergencyAlertRecord();
        record.alertId = "alert_" + now + "_" + generateSecureToken().substring(0, 6);
        record.ackToken = generateSecureToken();
        record.header = header;
        record.reason = reason;
        record.details = details;
        record.latitude = latitude;
        record.longitude = longitude;
        record.hasLocation = hasLocation && EmergencyMessageFormatter.hasValidCoordinates(latitude, longitude);
        record.audioUrl = audioUrl;
        record.createdAtMs = now;
        record.expiresAtMs = LocationRetentionManager.computeExpiryTimestamp(now);
        record.retryAttempt = 0;
        record.escalationLevel = EscalationPlan.LEVEL_PRIMARY;
        record.cloudSynced = false;
        record.smsDispatched = false;
        record.acknowledged = false;

        // 1. Encrypt and save locally BEFORE attempting network or SMS delivery.
        boolean savedEncrypted = EncryptedAlertQueue.saveEncrypted(appContext, record);
        Log.d(TAG, "Encrypted local save before send: saved=" + savedEncrypted + ", id=" + record.alertId);
        saveLatestAlertIds(appContext, record.alertId, record.ackToken);

        // 2. Check connectivity: attempt Cloud first if online, otherwise immediate SMS failover.
        if (isInternetAvailable(appContext)) {
            attemptCloudThenNotify(appContext, record, callback);
        } else {
            Log.w(TAG, "Internet unavailable — switching immediately to cellular SMS failover");
            SmsHelper.SmsDispatchResult smsResult = sendTierSms(appContext, record, EscalationPlan.LEVEL_PRIMARY);
            record.smsDispatched = smsResult.hasQueuedAny();
            EncryptedAlertQueue.saveEncrypted(appContext, record);
            AlertEscalationService.startForAlert(appContext, record.alertId);
            if (callback != null) {
                callback.onDispatched(record, smsResult, true);
            }
        }
    }

    private static void attemptCloudThenNotify(
            Context appContext,
            EmergencyAlertRecord record,
            @Nullable DispatchCallback callback) {
        final AtomicBoolean handled = new AtomicBoolean(false);
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        Runnable timeoutTask = () -> {
            if (handled.compareAndSet(false, true)) {
                Log.w(TAG, "Cloud dispatch timed out — switching to SMS failover + retry backoff");
                SmsHelper.SmsDispatchResult smsResult = sendTierSms(appContext, record, EscalationPlan.LEVEL_PRIMARY);
                record.smsDispatched = smsResult.hasQueuedAny();
                EncryptedAlertQueue.saveEncrypted(appContext, record);
                AlertEscalationService.startForAlert(appContext, record.alertId);
                if (callback != null) {
                    callback.onDispatched(record, smsResult, true);
                }
            }
        };
        mainHandler.postDelayed(timeoutTask, CLOUD_TIMEOUT_MS);

        writeAlertToFirebase(record, success -> {
            mainHandler.removeCallbacks(timeoutTask);
            if (handled.compareAndSet(false, true)) {
                record.cloudSynced = success;
                // Also send Level 1 SMS containing the one-time browser confirmation link.
                SmsHelper.SmsDispatchResult smsResult = sendTierSms(appContext, record, EscalationPlan.LEVEL_PRIMARY);
                record.smsDispatched = smsResult.hasQueuedAny();
                EncryptedAlertQueue.saveEncrypted(appContext, record);
                AlertEscalationService.startForAlert(appContext, record.alertId);
                if (callback != null) {
                    callback.onDispatched(record, smsResult, !success);
                }
            } else if (success) {
                // Late cloud completion after timeout failover still marks cloudSynced = true.
                record.cloudSynced = true;
                EncryptedAlertQueue.saveEncrypted(appContext, record);
            }
        });
    }

    public interface CloudWriteListener {
        void onResult(boolean success);
    }

    public static void writeAlertToFirebase(EmergencyAlertRecord record, @Nullable CloudWriteListener listener) {
        if (record == null || record.ackToken == null) {
            if (listener != null) listener.onResult(false);
            return;
        }
        DatabaseReference root = FirebaseDatabase.getInstance().getReference();
        Map<String, Object> updates = new HashMap<>();

        Map<String, Object> tokenPayload = new HashMap<>();
        tokenPayload.put("alertId", record.alertId);
        tokenPayload.put("header", record.header);
        tokenPayload.put("reason", record.reason != null ? record.reason : "Emergency SOS");
        tokenPayload.put("latitude", record.latitude);
        tokenPayload.put("longitude", record.longitude);
        tokenPayload.put("hasLocation", record.hasLocation);
        tokenPayload.put("audioUrl", record.audioUrl != null ? record.audioUrl : "");
        tokenPayload.put("createdAt", record.createdAtMs);
        tokenPayload.put("expiresAt", record.expiresAtMs);
        tokenPayload.put("acknowledged", record.acknowledged);
        tokenPayload.put("used", record.acknowledged);
        tokenPayload.put("escalationLevel", record.escalationLevel);
        updates.put("AlertTokens/" + record.ackToken, tokenPayload);

        SOSLog log = new SOSLog(
                String.valueOf(record.createdAtMs),
                record.reason != null ? record.reason : "Emergency SOS",
                record.latitude,
                record.longitude,
                record.audioUrl != null ? record.audioUrl : ""
        );
        log.expiresAt = record.expiresAtMs;
        updates.put("emergency_logs/" + record.alertId, log);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            updates.put("alerts/" + user.getUid() + "/" + record.alertId, log);
        }

        root.updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    if (listener != null) listener.onResult(true);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Firebase alert write failed: " + e.getMessage());
                    if (listener != null) listener.onResult(false);
                });
    }

    public static SmsHelper.SmsDispatchResult sendTierSms(
            Context context,
            EmergencyAlertRecord record,
            int escalationLevel) {
        List<String> allContacts = SmsHelper.getSavedEmergencyNumbers(context);
        if (allContacts.isEmpty()) {
            return new SmsHelper.SmsDispatchResult(0, 0, 0, !SmsHelper.hasSmsPermission(context), true);
        }
        List<String> tierRecipients = EscalationPlan.getRecipientsForLevel(allContacts, escalationLevel);
        String ackUrl = EmergencyMessageFormatter.buildSecureAckUrl(record.ackToken);
        String header = escalationLevel >= EscalationPlan.LEVEL_SECONDARY
                ? "ESCALATED SOS (LEVEL " + escalationLevel + " - NO REPLY)!"
                : record.header;
        String message = EmergencyMessageFormatter.buildEmergencyMessage(
                header,
                record.reason,
                record.details,
                record.latitude,
                record.longitude,
                record.hasLocation,
                record.audioUrl,
                ackUrl
        );
        return SmsHelper.sendAlertToRecipients(context, tierRecipients, message, record.alertId);
    }

    private static void saveLatestAlertIds(Context context, String alertId, String ackToken) {
        SharedPreferences prefs = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_LATEST_ALERT_ID, alertId)
                .putString(KEY_LATEST_ACK_TOKEN, ackToken)
                .apply();
    }

    public static String getLatestAlertId(Context context) {
        if (context == null) return null;
        return context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LATEST_ALERT_ID, null);
    }

    public static String getLatestAckToken(Context context) {
        if (context == null) return null;
        return context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LATEST_ACK_TOKEN, null);
    }
}
