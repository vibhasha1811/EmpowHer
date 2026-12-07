package com.example.woshield;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.preference.PreferenceManager;
import android.telephony.SmsManager;
import android.telephony.SubscriptionManager;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reliably resolves the platform SmsManager, splits multipart payloads, and tracks carrier status.
 */
public class SmsHelper {

    private static final String TAG = "SmsHelper";
    private static final AtomicInteger REQUEST_CODE_COUNTER = new AtomicInteger(1000);

    public static final class SmsDispatchResult {
        public final int totalContacts;
        public final int queuedCount;
        public final int failedCount;
        public final boolean permissionMissing;
        public final boolean noContacts;

        public SmsDispatchResult(
                int totalContacts,
                int queuedCount,
                int failedCount,
                boolean permissionMissing,
                boolean noContacts) {
            this.totalContacts = totalContacts;
            this.queuedCount = queuedCount;
            this.failedCount = failedCount;
            this.permissionMissing = permissionMissing;
            this.noContacts = noContacts;
        }

        public boolean hasQueuedAny() {
            return queuedCount > 0;
        }
    }

    public static boolean hasSmsPermission(Context context) {
        return context != null
                && ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static List<String> getSavedEmergencyNumbers(Context context) {
        if (context == null) {
            return new ArrayList<>();
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String contactsJson = prefs.getString("emergency_contacts", "[]");
        return EmergencyMessageFormatter.extractValidNumbers(contactsJson);
    }

    /**
     * Dispatches an emergency alert message to all saved deduplicated contacts and reports counts.
     */
    public static SmsDispatchResult sendEmergencyAlertToSavedContacts(Context context, String message) {
        if (!hasSmsPermission(context)) {
            Log.e(TAG, "SEND_SMS permission is not granted");
            return new SmsDispatchResult(0, 0, 0, true, false);
        }

        List<String> numbers = getSavedEmergencyNumbers(context);
        if (numbers.isEmpty()) {
            Log.w(TAG, "No saved emergency contacts found");
            return new SmsDispatchResult(0, 0, 0, false, true);
        }

        int queued = 0;
        int failed = 0;
        for (String number : numbers) {
            if (sendSMS(context, number, message, null)) {
                queued++;
            } else {
                failed++;
            }
        }
        return new SmsDispatchResult(numbers.size(), queued, failed, false, false);
    }

    /**
     * Dispatches an alert message to an explicit subset of recipients (used for tiered escalation).
     */
    public static SmsDispatchResult sendAlertToRecipients(
            Context context,
            List<String> recipients,
            String message,
            String alertId) {
        if (!hasSmsPermission(context)) {
            Log.e(TAG, "SEND_SMS permission is not granted");
            return new SmsDispatchResult(0, 0, 0, true, false);
        }
        if (recipients == null || recipients.isEmpty()) {
            return new SmsDispatchResult(0, 0, 0, false, true);
        }
        int queued = 0;
        int failed = 0;
        for (String number : recipients) {
            if (sendSMS(context, number, message, alertId)) {
                queued++;
            } else {
                failed++;
            }
        }
        return new SmsDispatchResult(recipients.size(), queued, failed, false, false);
    }

    public static boolean sendSMS(Context context, String phoneNumber, String message) {
        return sendSMS(context, phoneNumber, message, null);
    }

    /**
     * Sends a single or multipart SMS to a normalized recipient number with sent/delivery tracking.
     */
    public static boolean sendSMS(Context context, String phoneNumber, String message, String alertId) {
        if (context == null || message == null || message.trim().isEmpty()) {
            Log.e(TAG, "Context or message is missing");
            return false;
        }
        if (!hasSmsPermission(context)) {
            Log.e(TAG, "SEND_SMS permission denied");
            return false;
        }

        String normalizedNumber = EmergencyMessageFormatter.normalizeDialableNumber(phoneNumber);
        if (normalizedNumber == null) {
            Log.e(TAG, "Invalid emergency phone number: " + phoneNumber);
            return false;
        }

        try {
            SmsManager smsManager = resolveSmsManager(context);
            if (smsManager == null) {
                Log.e(TAG, "SmsManager is null");
                return false;
            }

            ArrayList<String> parts = smsManager.divideMessage(message);
            if (parts == null || parts.isEmpty()) {
                Log.e(TAG, "divideMessage returned empty parts");
                return false;
            }

            if (parts.size() > 1) {
                ArrayList<PendingIntent> sentIntents = new ArrayList<>(parts.size());
                ArrayList<PendingIntent> deliveryIntents = new ArrayList<>(parts.size());
                for (int i = 0; i < parts.size(); i++) {
                    sentIntents.add(createStatusPendingIntent(
                            context, SmsStatusReceiver.ACTION_SMS_SENT, normalizedNumber, i, parts.size(), alertId));
                    deliveryIntents.add(createStatusPendingIntent(
                            context, SmsStatusReceiver.ACTION_SMS_DELIVERED, normalizedNumber, i, parts.size(), alertId));
                }
                smsManager.sendMultipartTextMessage(normalizedNumber, null, parts, sentIntents, deliveryIntents);
            } else {
                PendingIntent sentIntent = createStatusPendingIntent(
                        context, SmsStatusReceiver.ACTION_SMS_SENT, normalizedNumber, 0, 1, alertId);
                PendingIntent deliveryIntent = createStatusPendingIntent(
                        context, SmsStatusReceiver.ACTION_SMS_DELIVERED, normalizedNumber, 0, 1, alertId);
                smsManager.sendTextMessage(normalizedNumber, null, parts.get(0), sentIntent, deliveryIntent);
            }

            Log.d(TAG, "Emergency SMS queued (" + parts.size() + " part(s)) for " + normalizedNumber);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to queue SMS to " + normalizedNumber + ": " + e.getMessage(), e);
            return false;
        }
    }

    private static SmsManager resolveSmsManager(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SmsManager smsManager = context.getSystemService(SmsManager.class);
            int defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId();
            if (smsManager != null && defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                try {
                    return smsManager.createForSubscriptionId(defaultSubId);
                } catch (Exception ignored) {
                    return smsManager;
                }
            }
            if (smsManager != null) {
                return smsManager;
            }
        }
        return SmsManager.getDefault();
    }

    private static PendingIntent createStatusPendingIntent(
            Context context,
            String action,
            String recipient,
            int partIndex,
            int totalParts,
            String alertId) {
        Intent intent = new Intent(context, SmsStatusReceiver.class);
        intent.setAction(action);
        intent.setPackage(context.getPackageName());
        intent.putExtra(SmsStatusReceiver.EXTRA_RECIPIENT, recipient);
        intent.putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex);
        intent.putExtra(SmsStatusReceiver.EXTRA_TOTAL_PARTS, totalParts);
        if (alertId != null) {
            intent.putExtra(SmsStatusReceiver.EXTRA_ALERT_ID, alertId);
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE_COUNTER.incrementAndGet(), intent, flags);
    }
}
