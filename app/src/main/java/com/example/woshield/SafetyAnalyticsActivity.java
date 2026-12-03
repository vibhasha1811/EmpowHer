package com.example.woshield;

import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * Displays live Firebase safety metrics for Admins.
 */
public class SafetyAnalyticsActivity extends AppCompatActivity {

    private TextView tvSos, tvZones, tvSafe, tvAck;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_safety_analytics);

        tvSos = findViewById(R.id.tv_analytics_sos);
        tvZones = findViewById(R.id.tv_analytics_zones);
        tvSafe = findViewById(R.id.tv_analytics_safe);
        tvAck = findViewById(R.id.tv_analytics_ack);

        loadMetrics();
    }

    private void loadMetrics() {
        DatabaseReference root = FirebaseDatabase.getInstance().getReference();

        root.child("emergency_logs").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                tvSos.setText("Active SOS Logs (24h window): " + snapshot.getChildrenCount());
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvSos.setText("Active SOS Logs: Unavailable");
            }
        });

        root.child("DangerZones").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                int approved = 0;
                int pending = 0;
                int rejected = 0;
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String status = ds.child("status").getValue(String.class);
                    if ("approved".equalsIgnoreCase(status)) approved++;
                    else if ("rejected".equalsIgnoreCase(status)) rejected++;
                    else pending++;
                }
                tvZones.setText("Danger Zones Breakdown\n• Approved: " + approved
                        + "\n• Pending Review: " + pending
                        + "\n• Rejected: " + rejected);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvZones.setText("Danger Zones: Unavailable");
            }
        });

        root.child(NearbySeedHelper.NODE_SAFE_PLACES).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                tvSafe.setText("Safe Places Registered: " + snapshot.getChildrenCount());
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvSafe.setText("Safe Places: Unavailable");
            }
        });

        root.child("AlertTokens").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                int total = 0;
                int confirmed = 0;
                for (DataSnapshot ds : snapshot.getChildren()) {
                    total++;
                    if (Boolean.TRUE.equals(ds.child("acknowledged").getValue(Boolean.class))) {
                        confirmed++;
                    }
                }
                tvAck.setText("One-Time Alert Confirmations\n• Confirmed: " + confirmed + " / " + total);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvAck.setText("Confirmations: Unavailable");
            }
        });
    }
}
