package com.example.woshield;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.FirebaseDatabase;

import java.util.HashMap;
import java.util.Map;

public class AdminDashboard extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_dashboard);

        LocationRetentionManager.purgeExpiredLocations(this);

        CardView cardDangerZones = findViewById(R.id.cardViewReports);
        CardView cardEmergencyLogs = findViewById(R.id.cardViewEmergencyLogs);
        CardView cardAnalytics = findViewById(R.id.cardViewAnalytics);
        CardView cardBroadcast = findViewById(R.id.cardViewBroadcast);
        Button btnLogout = findViewById(R.id.btnLogout);

        cardDangerZones.setOnClickListener(v ->
                startActivity(new Intent(AdminDashboard.this, DangerZoneApprovalActivity.class)));

        cardEmergencyLogs.setOnClickListener(v ->
                startActivity(new Intent(AdminDashboard.this, SOSLogActivity.class)));

        cardAnalytics.setOnClickListener(v ->
                startActivity(new Intent(AdminDashboard.this, SafetyAnalyticsActivity.class)));

        cardBroadcast.setOnClickListener(v -> showBroadcastDialog());

        btnLogout.setOnClickListener(v -> {
            SessionManager.clearSession(this);
            FirebaseAuth.getInstance().signOut();
            Intent intent = new Intent(AdminDashboard.this, LoginActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    private void showBroadcastDialog() {
        final EditText input = new EditText(this);
        input.setHint("Enter safety advisory for all users...");
        new AlertDialog.Builder(this)
                .setTitle("Broadcast Safety Alert")
                .setMessage("Publish an alert banner visible on all users' Home screens (auto-expires in 24h):")
                .setView(input)
                .setPositiveButton("Broadcast", (dialog, which) -> {
                    String msg = input.getText().toString().trim();
                    if (msg.isEmpty()) {
                        Toast.makeText(this, "Enter an alert message", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long now = System.currentTimeMillis();
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("message", msg);
                    payload.put("timestamp", now);
                    payload.put("expiresAt", LocationRetentionManager.computeExpiryTimestamp(now));
                    FirebaseDatabase.getInstance().getReference("BroadcastAlerts")
                            .child("latest")
                            .setValue(payload)
                            .addOnSuccessListener(aVoid ->
                                    Toast.makeText(this, "Broadcast alert published!", Toast.LENGTH_SHORT).show())
                            .addOnFailureListener(e ->
                                    Toast.makeText(this, "Broadcast failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
