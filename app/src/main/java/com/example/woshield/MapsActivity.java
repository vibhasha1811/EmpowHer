package com.example.woshield;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.FragmentActivity;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MapsActivity extends FragmentActivity implements OnMapReadyCallback {

    private static final String TAG = "MapsActivity";
    private static final int LOCATION_REQUEST_CODE = 1;

    private GoogleMap mMap;
    private FusedLocationProviderClient fusedLocationClient;
    private final List<LatLng> dangerZones = new ArrayList<>();
    private final List<SafePlace> safePlaces = new ArrayList<>();
    private final List<Circle> mapCircles = new ArrayList<>();
    private final List<Marker> mapMarkers = new ArrayList<>();
    private LatLng userLocation;

    private DatabaseReference dangerZoneRef;
    private DatabaseReference safePlacesRef;
    private ValueEventListener dangerZonesListener;
    private ValueEventListener safePlacesListener;

    private Button btnCheckDangerZone;
    private Button btnSeedNearbyData;
    private boolean cameraCenteredOnUser = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maps);

        btnCheckDangerZone = findViewById(R.id.btn_check_danger_zone);
        btnSeedNearbyData = findViewById(R.id.btn_seed_nearby_data);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        FirebaseDatabase db = FirebaseDatabase.getInstance();
        dangerZoneRef = db.getReference(NearbySeedHelper.NODE_DANGER_ZONES);
        safePlacesRef = db.getReference(NearbySeedHelper.NODE_SAFE_PLACES);

        btnCheckDangerZone.setOnClickListener(v -> checkUserInDangerZone());
        btnSeedNearbyData.setOnClickListener(v -> seedAroundUserLocation());

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        getUserLocation();
        attachDatabaseListeners();
        NearbySeedHelper.seedIfEmpty(this, fusedLocationClient, (success, lat, lon, safeCount, dangerCount) -> {
            if (success && (safeCount > 0 || dangerCount > 0) && mMap != null && !cameraCenteredOnUser) {
                mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), 15f));
            }
        });

        mMap.setOnMapLongClickListener(this::addDangerZone);
    }

    private void seedAroundUserLocation() {
        btnSeedNearbyData.setEnabled(false);
        Toast.makeText(this, "Seeding nearby safe & danger locations...", Toast.LENGTH_SHORT).show();
        NearbySeedHelper.seedAroundCurrentLocation(this, fusedLocationClient, true,
                (success, centerLat, centerLon, safeCount, dangerCount) -> {
                    btnSeedNearbyData.setEnabled(true);
                    if (success && mMap != null) {
                        LatLng center = new LatLng(centerLat, centerLon);
                        userLocation = center;
                        mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(center, 15f));
                    }
                });
    }

    @SuppressLint("MissingPermission")
    private void getUserLocation() {
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_REQUEST_CODE);
            return;
        }
        if (mMap != null) {
            mMap.setMyLocationEnabled(true);
        }
        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            if (location != null) {
                userLocation = new LatLng(location.getLatitude(), location.getLongitude());
                if (mMap != null && !cameraCenteredOnUser) {
                    cameraCenteredOnUser = true;
                    mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(userLocation, 15f));
                }
            }
        });
    }

    private void attachDatabaseListeners() {
        dangerZonesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                dangerZones.clear();
                for (DataSnapshot zoneSnapshot : snapshot.getChildren()) {
                    Double lat = zoneSnapshot.child("latitude").getValue(Double.class);
                    Double lng = zoneSnapshot.child("longitude").getValue(Double.class);
                    String status = zoneSnapshot.child("status").getValue(String.class);
                    if (lat == null || lng == null || "rejected".equalsIgnoreCase(status)) {
                        continue;
                    }
                    dangerZones.add(new LatLng(lat, lng));
                }
                redrawMapOverlays(snapshot);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load danger zones", error.toException());
            }
        };
        dangerZoneRef.addValueEventListener(dangerZonesListener);

        safePlacesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                safePlaces.clear();
                for (DataSnapshot placeSnapshot : snapshot.getChildren()) {
                    SafePlace place = placeSnapshot.getValue(SafePlace.class);
                    if (place != null && EmergencyMessageFormatter.hasValidCoordinates(
                            place.getLatitude(), place.getLongitude())) {
                        safePlaces.add(place);
                    }
                }
                dangerZoneRef.addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot dangerSnapshot) {
                        redrawMapOverlays(dangerSnapshot);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                    }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load safe places", error.toException());
            }
        };
        safePlacesRef.addValueEventListener(safePlacesListener);
    }

    private void redrawMapOverlays(DataSnapshot dangerSnapshot) {
        if (mMap == null) {
            return;
        }
        for (Circle circle : mapCircles) {
            circle.remove();
        }
        mapCircles.clear();
        for (Marker marker : mapMarkers) {
            marker.remove();
        }
        mapMarkers.clear();

        if (dangerSnapshot != null) {
            for (DataSnapshot zoneSnapshot : dangerSnapshot.getChildren()) {
                Double lat = zoneSnapshot.child("latitude").getValue(Double.class);
                Double lng = zoneSnapshot.child("longitude").getValue(Double.class);
                if (lat == null || lng == null) {
                    continue;
                }
                String status = zoneSnapshot.child("status").getValue(String.class);
                if ("rejected".equalsIgnoreCase(status)) {
                    continue;
                }
                String desc = zoneSnapshot.child("description").getValue(String.class);
                String title = (desc != null && !desc.trim().isEmpty()) ? desc : "Reported Danger Zone";
                boolean isPending = "pending".equalsIgnoreCase(status);
                int strokeColor = isPending ? 0xFFF57C00 : 0xFFD32F2F;
                int fillColor = isPending ? 0x33F57C00 : 0x44E53935;
                float markerHue = isPending ? BitmapDescriptorFactory.HUE_ORANGE : BitmapDescriptorFactory.HUE_RED;

                LatLng loc = new LatLng(lat, lng);
                mapCircles.add(mMap.addCircle(new CircleOptions()
                        .center(loc)
                        .radius(100)
                        .strokeWidth(3f)
                        .strokeColor(strokeColor)
                        .fillColor(fillColor)));
                Marker marker = mMap.addMarker(new MarkerOptions()
                        .position(loc)
                        .title(title)
                        .snippet(isPending ? "Danger Zone (Pending Review)" : "Approved Danger Zone")
                        .icon(BitmapDescriptorFactory.defaultMarker(markerHue)));
                if (marker != null) {
                    mapMarkers.add(marker);
                }
            }
        }

        for (SafePlace place : safePlaces) {
            LatLng loc = new LatLng(place.getLatitude(), place.getLongitude());
            mapCircles.add(mMap.addCircle(new CircleOptions()
                    .center(loc)
                    .radius(100)
                    .strokeWidth(3f)
                    .strokeColor(0xFF00897B)
                    .fillColor(0x3300897B)));
            String snippet = place.getCategory() != null ? place.getCategory().replace('_', ' ') : "Safe Location";
            if (place.getNotes() != null && !place.getNotes().isEmpty()) {
                snippet += " - " + place.getNotes();
            }
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .position(loc)
                    .title(place.getName() != null ? place.getName() : "Safe Location")
                    .snippet(snippet)
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)));
            if (marker != null) {
                mapMarkers.add(marker);
            }
        }
    }

    private void checkUserInDangerZone() {
        if (userLocation == null) {
            Toast.makeText(this, "Fetching your current location...", Toast.LENGTH_SHORT).show();
            getUserLocation();
            return;
        }
        for (LatLng zone : dangerZones) {
            float[] results = new float[1];
            Location.distanceBetween(userLocation.latitude, userLocation.longitude, zone.latitude, zone.longitude, results);
            if (results[0] < 100) {
                Toast.makeText(this, "Warning: You are inside a danger zone!", Toast.LENGTH_LONG).show();
                return;
            }
        }

        SafePlace nearestSafe = null;
        float nearestDistance = Float.MAX_VALUE;
        for (SafePlace place : safePlaces) {
            float[] results = new float[1];
            Location.distanceBetween(userLocation.latitude, userLocation.longitude,
                    place.getLatitude(), place.getLongitude(), results);
            if (results[0] < nearestDistance) {
                nearestDistance = results[0];
                nearestSafe = place;
            }
        }

        if (nearestSafe != null && nearestDistance <= 150) {
            Toast.makeText(this, "Safe Area: Near " + nearestSafe.getName(), Toast.LENGTH_LONG).show();
        } else if (nearestSafe != null) {
            Toast.makeText(this, String.format(Locale.US,
                    "You are safe. Nearest safe place: %s (%.0fm away)",
                    nearestSafe.getName(), nearestDistance), Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "You are safe.", Toast.LENGTH_SHORT).show();
        }
    }

    private void addDangerZone(LatLng latLng) {
        String key = dangerZoneRef.push().getKey();
        if (key == null) {
            return;
        }
        Dataholder zone = new Dataholder(
                "user.report@empowher.app",
                "User-marked Danger Zone",
                "Marked via long-press on Safety Map",
                latLng.latitude,
                latLng.longitude
        );
        zone.setStatus("approved");
        dangerZoneRef.child(key).setValue(zone)
                .addOnSuccessListener(aVoid -> Toast.makeText(this, "Danger Zone Added", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e -> Toast.makeText(this, "Failed to add: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_REQUEST_CODE && EmergencyLocationHelper.hasLocationPermission(this)) {
            getUserLocation();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (dangerZoneRef != null && dangerZonesListener != null) {
            dangerZoneRef.removeEventListener(dangerZonesListener);
        }
        if (safePlacesRef != null && safePlacesListener != null) {
            safePlacesRef.removeEventListener(safePlacesListener);
        }
    }
}
