package com.example.woshield;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;
import android.util.Log;
import android.widget.Toast;

/**
 * Tracks carrier dispatch and delivery results for emergency SMS messages
 * and notifies the escalation/retry service on failure.
 */
public class SmsStatusReceiver extends BroadcastReceiver {

    public static final String ACTION_SMS_SENT = "com.example.woshield.ACTION_SMS_SENT";
    public static final String ACTION_SMS_DELIVERED = "com.example.woshield.ACTION_SMS_DELIVERED";
    public static final String EXTRA_RECIPIENT = "recipient";
    public static final String EXTRA_PART_INDEX = "part_index";
    public static final String EXTRA_TOTAL_PARTS = "total_parts";
    public static final String EXTRA_ALERT_ID = "alert_id";

    private static final String TAG = "SmsStatusReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        String recipient = intent.getStringExtra(EXTRA_RECIPIENT);
        String targetLabel = (recipient == null || recipient.isEmpty()) ? "contact" : recipient;
        int partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0);
        int totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1);
        String alertId = intent.getStringExtra(EXTRA_ALERT_ID);

        if (ACTION_SMS_SENT.equals(action)) {
            handleSentResult(context, getResultCode(), intent.getIntExtra("errorCode", -1),
                    targetLabel, partIndex, totalParts, alertId);
        } else if (ACTION_SMS_DELIVERED.equals(action)) {
            if (getResultCode() == Activity.RESULT_OK) {
                Log.d(TAG, "Emergency SMS delivered to " + targetLabel + " (part " + (partIndex + 1) + "/" + totalParts + ")");
            } else {
                Log.w(TAG, "Emergency SMS delivery status=" + getResultCode() + " for " + targetLabel);
            }
        }
    }

    private void handleSentResult(
            Context context,
            int resultCode,
            int errorCode,
            String targetLabel,
            int partIndex,
            int totalParts,
            String alertId) {
        if (resultCode == Activity.RESULT_OK) {
            Log.d(TAG, "Emergency SMS sent to " + targetLabel + " (part " + (partIndex + 1) + "/" + totalParts + ")");
            return;
        }

        String reason;
        switch (resultCode) {
            case SmsManager.RESULT_ERROR_NO_SERVICE:
                reason = "No cellular service";
                break;
            case SmsManager.RESULT_ERROR_RADIO_OFF:
                reason = "Cellular radio off (Airplane mode)";
                break;
            case SmsManager.RESULT_ERROR_NULL_PDU:
                reason = "Invalid SMS PDU";
                break;
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
            default:
                reason = "Carrier error" + (errorCode != -1 ? " (" + errorCode + ")" : "");
                break;
        }

        Log.e(TAG, "Emergency SMS failed for " + targetLabel + ": " + reason + " [code=" + resultCode + "]");
        if (partIndex == 0) {
            Toast.makeText(
                    context.getApplicationContext(),
                    "Alert SMS failed for " + targetLabel + ": " + reason + " (scheduling retry)",
                    Toast.LENGTH_LONG
            ).show();
            if (alertId != null && !alertId.isEmpty()) {
                AlertEscalationService.scheduleRetry(context, alertId);
            }
        }
    }
}
