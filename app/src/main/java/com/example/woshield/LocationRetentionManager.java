package com.example.woshield;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * Enforces 24-hour location retention across local and Firebase RTDB nodes.
 */
public final class LocationRetentionManager {

    public static final long RETENTION_WINDOW_MS = 24L * 60L * 60L * 1000L; // 24 hours
    private static final String TAG = "LocationRetention";

    private LocationRetentionManager() {
    }

    public static long computeExpiryTimestamp(long createdAtMs) {
        return createdAtMs + RETENTION_WINDOW_MS;
    }

    public static boolean isExpired(long createdAtMs, long nowMs) {
        if (createdAtMs <= 0L) {
            return false;
        }
        return (nowMs - createdAtMs) >= RETENTION_WINDOW_MS;
    }

    public static boolean isExpiredByExpiresAt(long expiresAtMs, long createdAtMs, long nowMs) {
        if (expiresAtMs > 0L) {
            return nowMs >= expiresAtMs;
        }
        return isExpired(createdAtMs, nowMs);
    }

    /**
     * Parses a millisecond timestamp string safely; returns 0 when unparseable.
     */
    public static long parseTimestampMillis(String timestampStr) {
        if (timestampStr == null || timestampStr.trim().isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(timestampStr.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    /**
     * Deletes location records older than 24 hours from emergency_logs, alerts, AlertTokens, and LiveLocations.
     */
    public static void purgeExpiredLocations(Context context) {
        long now = System.currentTimeMillis();
        DatabaseReference root = FirebaseDatabase.getInstance().getReference();

        purgeNodeByTimestamp(root.child("emergency_logs"), "timestamp", now);
        purgeNodeByTimestamp(root.child("AlertTokens"), "createdAt", now);
        purgeNodeByTimestamp(root.child("LiveLocations"), "timestamp", now);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            purgeNodeByTimestamp(root.child("alerts").child(user.getUid()), "timestamp", now);
        }

        // Also runs EncryptedAlertQueue TTL cleanup for local persisted alerts.
        if (context != null) {
            EncryptedAlertQueue.loadAll(context);
        }
    }

    private static void purgeNodeByTimestamp(DatabaseReference nodeRef, String timestampKey, long now) {
        nodeRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot child : snapshot.getChildren()) {
                    Long expiresAt = child.child("expiresAt").getValue(Long.class);
                    long createdAt = readTimestamp(child.child(timestampKey).getValue());
                    if (isExpiredByExpiresAt(expiresAt != null ? expiresAt : 0L, createdAt, now)) {
                        child.getRef().removeValue()
                                .addOnFailureListener(e -> Log.w(TAG, "Failed pruning expired record", e));
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Purge cancelled for " + nodeRef.getKey() + ": " + error.getMessage());
            }
        });
    }

    private static long readTimestamp(Object raw) {
        if (raw instanceof Long) {
            return (Long) raw;
        }
        if (raw instanceof Integer) {
            return ((Integer) raw).longValue();
        }
        if (raw instanceof String) {
            return parseTimestampMillis((String) raw);
        }
        return 0L;
    }
}
