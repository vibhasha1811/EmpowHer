package com.example.woshield;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Generates and seeds nearby SafePlaces and DangerZones around the user's current coordinates
 * in Firebase Realtime Database.
 */
public final class NearbySeedHelper {

    public static final String NODE_SAFE_PLACES = "SafePlaces";
    public static final String NODE_DANGER_ZONES = "DangerZones";

    // Fallback coordinates used only when live GPS/last-known location is unavailable.
    public static final double FALLBACK_LAT = 18.46225;
    public static final double FALLBACK_LON = 73.864972;

    private static final String TAG = "NearbySeedHelper";
    private static final double METERS_PER_LAT_DEGREE = 111320.0;

    public interface SeedCallback {
        void onComplete(boolean success, double centerLat, double centerLon, int safeCount, int dangerCount);
    }

    private NearbySeedHelper() {
    }

    /**
     * Offsets a coordinate pair by meters north and meters east on WGS-84 approximation.
     */
    public static double[] offsetCoordinates(double baseLat, double baseLon, double metersNorth, double metersEast) {
        double dLat = metersNorth / METERS_PER_LAT_DEGREE;
        double cosLat = Math.cos(Math.toRadians(baseLat));
        if (Math.abs(cosLat) < 1e-6) {
            cosLat = 1e-6;
        }
        double dLon = metersEast / (METERS_PER_LAT_DEGREE * cosLat);
        return new double[]{baseLat + dLat, baseLon + dLon};
    }

    /**
     * Builds deterministic nearby safe places around the supplied center coordinates.
     */
    public static Map<String, SafePlace> buildNearbySafePlaces(double centerLat, double centerLon, long nowMs) {
        Map<String, SafePlace> places = new LinkedHashMap<>();

        double[] c1 = offsetCoordinates(centerLat, centerLon, 140, 120);
        places.put("seed_safe_1", new SafePlace(
                "seed_safe_1",
                "24/7 Women Safety Help Desk",
                "WOMEN_HELP_DESK",
                formatAreaLabel(c1[0], c1[1]),
                c1[0],
                c1[1],
                "Staffed safety booth with emergency response helpline access",
                nowMs
        ));

        double[] c2 = offsetCoordinates(centerLat, centerLon, 240, -240);
        places.put("seed_safe_2", new SafePlace(
                "seed_safe_2",
                "Nearest Police Assistance Post",
                "POLICE",
                formatAreaLabel(c2[0], c2[1]),
                c2[0],
                c2[1],
                "24-hour police patrol and emergency shelter point",
                nowMs
        ));

        double[] c3 = offsetCoordinates(centerLat, centerLon, -320, 340);
        places.put("seed_safe_3", new SafePlace(
                "seed_safe_3",
                "Emergency Medical Care Hospital",
                "HOSPITAL",
                formatAreaLabel(c3[0], c3[1]),
                c3[0],
                c3[1],
                "24/7 emergency medical entrance with security desk",
                nowMs
        ));

        double[] c4 = offsetCoordinates(centerLat, centerLon, -420, -350);
        places.put("seed_safe_4", new SafePlace(
                "seed_safe_4",
                "Well-Lit Main Transit Hub",
                "TRANSIT_HUB",
                formatAreaLabel(c4[0], c4[1]),
                c4[0],
                c4[1],
                "CCTV-monitored public transit point with bright lighting",
                nowMs
        ));

        double[] c5 = offsetCoordinates(centerLat, centerLon, 580, 90);
        places.put("seed_safe_5", new SafePlace(
                "seed_safe_5",
                "Verified Women Safe Shelter",
                "SAFE_SHELTER",
                formatAreaLabel(c5[0], c5[1]),
                c5[0],
                c5[1],
                "Verified safe haven and community support center",
                nowMs
        ));

        return places;
    }

    /**
     * Builds deterministic nearby danger zones around the supplied center coordinates.
     */
    public static Map<String, Dataholder> buildNearbyDangerZones(double centerLat, double centerLon) {
        Map<String, Dataholder> zones = new LinkedHashMap<>();

        double[] d1 = offsetCoordinates(centerLat, centerLon, 40, 210);
        Dataholder z1 = new Dataholder(
                "safety.monitor@empowher.app",
                "Unlit Pedestrian Alleyway",
                "Broken streetlights creating dark blindspot after dusk. Avoid walking alone.",
                d1[0],
                d1[1]
        );
        z1.setStatus("approved");
        zones.put("seed_danger_1", z1);

        double[] d2 = offsetCoordinates(centerLat, centerLon, -360, 120);
        Dataholder z2 = new Dataholder(
                "safety.monitor@empowher.app",
                "Isolated Service Road Stretch",
                "Low foot traffic and minimal lighting reported at night.",
                d2[0],
                d2[1]
        );
        z2.setStatus("approved");
        zones.put("seed_danger_2", z2);

        double[] d3 = offsetCoordinates(centerLat, centerLon, -120, -520);
        Dataholder z3 = new Dataholder(
                "safety.monitor@empowher.app",
                "Dark Underpass Crossing",
                "Poor visibility and unpatrolled passage; take main illuminated road instead.",
                d3[0],
                d3[1]
        );
        z3.setStatus("approved");
        zones.put("seed_danger_3", z3);

        double[] d4 = offsetCoordinates(centerLat, centerLon, 440, -280);
        Dataholder z4 = new Dataholder(
                "community.report@empowher.app",
                "Poorly Lit Parking Corner",
                "Pending admin review after commuter alert regarding insufficient security lights.",
                d4[0],
                d4[1]
        );
        z4.setStatus("pending");
        zones.put("seed_danger_4", z4);

        return zones;
    }

    private static String formatAreaLabel(double lat, double lon) {
        return String.format(Locale.US, "Nearby Location (%.5f, %.5f)", lat, lon);
    }

    /**
     * Seeds nearby safe places and danger zones only if either database node is currently empty.
     */
    public static void seedIfEmpty(
            Context context,
            FusedLocationProviderClient fusedLocationClient,
            @Nullable SeedCallback callback) {
        DatabaseReference rootRef = FirebaseDatabase.getInstance().getReference();
        rootRef.child(NODE_SAFE_PLACES).limitToFirst(1).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot safeSnap) {
                rootRef.child(NODE_DANGER_ZONES).limitToFirst(1).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot dangerSnap) {
                        if (!safeSnap.exists() || !dangerSnap.exists()) {
                            seedAroundCurrentLocation(context, fusedLocationClient, false, callback);
                        } else if (callback != null) {
                            callback.onComplete(true, 0, 0, 0, 0);
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        Log.e(TAG, "DangerZones check cancelled: " + error.getMessage());
                    }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "SafePlaces check cancelled: " + error.getMessage());
            }
        });
    }

    /**
     * Fetches the device's current location (with fallback coordinates) and writes seeded
     * safe places and danger zones to Firebase Realtime Database.
     */
    public static void seedAroundCurrentLocation(
            Context context,
            FusedLocationProviderClient fusedLocationClient,
            boolean showToast,
            @Nullable SeedCallback callback) {
        EmergencyLocationHelper.fetchBestLocation(context, fusedLocationClient, location -> {
            boolean usingLiveLocation = location != null
                    && EmergencyMessageFormatter.hasValidCoordinates(location.getLatitude(), location.getLongitude());
            double centerLat = usingLiveLocation ? location.getLatitude() : FALLBACK_LAT;
            double centerLon = usingLiveLocation ? location.getLongitude() : FALLBACK_LON;

            seedAtCoordinates(context, centerLat, centerLon, usingLiveLocation, showToast, callback);
        });
    }

    private static void seedAtCoordinates(
            Context context,
            double centerLat,
            double centerLon,
            boolean usedLiveLocation,
            boolean showToast,
            @Nullable SeedCallback callback) {
        long nowMs = System.currentTimeMillis();
        Map<String, SafePlace> safePlaces = buildNearbySafePlaces(centerLat, centerLon, nowMs);
        Map<String, Dataholder> dangerZones = buildNearbyDangerZones(centerLat, centerLon);

        Map<String, Object> updates = new HashMap<>();
        for (Map.Entry<String, SafePlace> entry : safePlaces.entrySet()) {
            updates.put(NODE_SAFE_PLACES + "/" + entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Dataholder> entry : dangerZones.entrySet()) {
            updates.put(NODE_DANGER_ZONES + "/" + entry.getKey(), entry.getValue());
        }

        FirebaseDatabase.getInstance().getReference().updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Seeded " + safePlaces.size() + " safe places and " + dangerZones.size()
                            + " danger zones near " + centerLat + "," + centerLon);
                    if (showToast && context != null) {
                        String originText = usedLiveLocation ? "your current location" : "default reference area";
                        Toast.makeText(
                                context,
                                "Seeded " + safePlaces.size() + " safe places & " + dangerZones.size()
                                        + " danger zones near " + originText,
                                Toast.LENGTH_LONG
                        ).show();
                    }
                    if (callback != null) {
                        callback.onComplete(true, centerLat, centerLon, safePlaces.size(), dangerZones.size());
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed to seed nearby safety data: " + e.getMessage(), e);
                    if (showToast && context != null) {
                        Toast.makeText(context, "Database seed failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    if (callback != null) {
                        callback.onComplete(false, centerLat, centerLon, 0, 0);
                    }
                });
    }
}
