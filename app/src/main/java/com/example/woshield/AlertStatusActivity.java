package com.example.woshield;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Displays real-time status of the latest encrypted SOS alert, retry backoff,
 * 60s -> 112 escalation tier, and browser confirmation link.
 */
public class AlertStatusActivity extends AppCompatActivity {

    private TextView tvStateBadge, tvSummary, tvDetails;
    private MaterialButton btnOpenAckBrowser, btnConfirmLocalAck, btnPurge24h;

    private EmergencyAlertRecord currentRecord;
    private DatabaseReference tokenRef;
    private ValueEventListener tokenListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_alert_status);

        tvStateBadge = findViewById(R.id.tv_alert_state_badge);
        tvSummary = findViewById(R.id.tv_alert_summary);
        tvDetails = findViewById(R.id.tv_alert_details);
        btnOpenAckBrowser = findViewById(R.id.btn_open_ack_browser);
        btnConfirmLocalAck = findViewById(R.id.btn_confirm_local_ack);
        btnPurge24h = findViewById(R.id.btn_purge_24h);

        loadLatestAlert();

        btnOpenAckBrowser.setOnClickListener(v -> {
            if (currentRecord == null || currentRecord.ackToken == null) return;
            String url = EmergencyMessageFormatter.buildSecureAckUrl(currentRecord.ackToken);
            if (url != null) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            }
        });

        btnConfirmLocalAck.setOnClickListener(v -> promptCancelWithPin());

        btnPurge24h.setOnClickListener(v -> {
            LocationRetentionManager.purgeExpiredLocations(this);
            Toast.makeText(this, "24-hour privacy location cleanup triggered", Toast.LENGTH_SHORT).show();
            loadLatestAlert();
        });
    }

    private void loadLatestAlert() {
        String latestId = ReliableAlertDispatcher.getLatestAlertId(this);
        if (latestId == null) {
            showNoActiveAlert();
            return;
        }
        currentRecord = EncryptedAlertQueue.loadById(this, latestId);
        if (currentRecord == null) {
            showNoActiveAlert();
            return;
        }

        btnOpenAckBrowser.setVisibility(View.VISIBLE);
        btnConfirmLocalAck.setVisibility(currentRecord.acknowledged ? View.GONE : View.VISIBLE);
        renderRecord();
        attachFirebaseTokenWatcher();
    }

    private void showNoActiveAlert() {
        tvStateBadge.setText("NO ACTIVE SOS");
        tvSummary.setText("No pending emergency alerts in the AES-256 local queue.");
        tvDetails.setText("When an SOS is triggered:\n• Saved locally with AES-256-GCM\n• Retries automatically (2s to 64s)\n• Switches to SMS if internet is down\n• Escalates Level 1 -> 60s -> Level 2 -> 60s -> 112\n• Auto-deletes location after 24 hours");
        btnOpenAckBrowser.setVisibility(View.GONE);
        btnConfirmLocalAck.setVisibility(View.GONE);
    }

    private void renderRecord() {
        if (currentRecord == null) return;

        tvStateBadge.setText(currentRecord.acknowledged
                ? "CONFIRMED / STOPPED"
                : "ACTIVE • LEVEL " + currentRecord.escalationLevel);
        tvSummary.setText(currentRecord.reason != null ? currentRecord.reason : "Emergency SOS Alert");

        SimpleDateFormat fmt = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault());
        String createdStr = fmt.format(new Date(currentRecord.createdAtMs));
        String expiresStr = fmt.format(new Date(currentRecord.expiresAtMs));
        String ackUrl = EmergencyMessageFormatter.buildSecureAckUrl(currentRecord.ackToken);

        String details = "Encryption: AES-256-GCM (AndroidKeyStore)"
                + "\nCloud Synced: " + (currentRecord.cloudSynced ? "Yes" : "Pending retry")
                + "\nSMS Dispatched: " + (currentRecord.smsDispatched ? "Yes" : "Pending")
                + "\nRetry Attempts: " + currentRecord.retryAttempt + " / " + AlertRetryPolicy.MAX_ATTEMPTS
                + "\nEscalation Level: " + describeLevel(currentRecord.escalationLevel)
                + "\nCreated: " + createdStr
                + "\nAuto-Deletes: " + expiresStr
                + "\nOne-Time Link: " + (ackUrl != null ? ackUrl : "N/A");
        tvDetails.setText(details);
    }

    private String describeLevel(int level) {
        if (level == EscalationPlan.LEVEL_PRIMARY) return "Level 1 (Primary Contact)";
        if (level == EscalationPlan.LEVEL_SECONDARY) return "Level 2 (Backup Contacts)";
        return "Level 3 (National Emergency 112)";
    }

    private void attachFirebaseTokenWatcher() {
        if (currentRecord == null || currentRecord.ackToken == null) return;
        tokenRef = FirebaseDatabase.getInstance().getReference("AlertTokens").child(currentRecord.ackToken);
        tokenListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists() || currentRecord == null) return;
                Boolean ack = snapshot.child("acknowledged").getValue(Boolean.class);
                Long level = snapshot.child("escalationLevel").getValue(Long.class);
                if (Boolean.TRUE.equals(ack)) {
                    currentRecord.acknowledged = true;
                    btnConfirmLocalAck.setVisibility(View.GONE);
                }
                if (level != null) {
                    currentRecord.escalationLevel = level.intValue();
                }
                renderRecord();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
            }
        };
        tokenRef.addValueEventListener(tokenListener);
    }

    private void promptCancelWithPin() {
        final EditText input = new EditText(this);
        input.setHint("Enter Safe or Duress PIN");
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);

        new AlertDialog.Builder(this)
                .setTitle("Stop Escalation")
                .setMessage("Enter your Safe PIN to stop alert, or Duress PIN if under coercion.")
                .setView(input)
                .setPositiveButton("Verify", (dialog, which) -> {
                    String pin = input.getText().toString().trim();
                    DuressPinManager.PinResult res = DuressPinManager.verifyPin(this, pin);
                    if (res == DuressPinManager.PinResult.SAFE_CANCEL) {
                        AlertEscalationService.cancelActiveAlert(this, currentRecord.alertId);
                        currentRecord.acknowledged = true;
                        renderRecord();
                        btnConfirmLocalAck.setVisibility(View.GONE);
                        Toast.makeText(this, "Alert cancelled and escalation stopped", Toast.LENGTH_SHORT).show();
                    } else if (res == DuressPinManager.PinResult.DURESS_TRIGGER) {
                        // Appear cancelled on UI while silently launching a Duress SOS.
                        Toast.makeText(this, "Alert cancelled", Toast.LENGTH_SHORT).show();
                        ReliableAlertDispatcher.dispatchEmergencyAlert(
                                getApplicationContext(),
                                "SILENT DURESS SOS ALERT!",
                                "DURESS PIN SILENT SOS",
                                "User cancelled under duress",
                                currentRecord.latitude,
                                currentRecord.longitude,
                                currentRecord.hasLocation,
                                currentRecord.audioUrl,
                                null
                        );
                        finish();
                    } else {
                        Toast.makeText(this, "Incorrect PIN", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Back", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tokenRef != null && tokenListener != null) {
            tokenRef.removeEventListener(tokenListener);
        }
    }
}
