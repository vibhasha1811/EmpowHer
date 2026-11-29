package com.example.woshield;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.tasks.Task;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.api.model.PlaceLikelihood;
import com.google.android.libraries.places.api.net.FindCurrentPlaceRequest;
import com.google.android.libraries.places.api.net.FindCurrentPlaceResponse;
import com.google.android.libraries.places.api.net.PlacesClient;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class Nearby_Safe extends AppCompatActivity implements OnMapReadyCallback {

    private MapView mapView;
    private GoogleMap googleMap;
    private Button btnFindSafePlaces;
    private Button btnSeedNearby;
    private FusedLocationProviderClient fusedLocationClient;
    private PlacesClient placesClient;

    private DatabaseReference safePlacesRef;
    private DatabaseReference dangerZonesRef;
    private ValueEventListener safePlacesListener;
    private ValueEventListener dangerZonesListener;

    private final List<Marker> dbMarkers = new ArrayList<>();
    private final List<Circle> dbCircles = new ArrayList<>();
    private final List<Marker> placesMarkers = new ArrayList<>();
    private boolean cameraCentered = false;

    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1;
    private static final String MAPVIEW_BUNDLE_KEY = "MapViewBundleKey";
    private static final String TAG = "Nearby_Safe";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nearby_safe);

        mapView = findViewById(R.id.mapView);
        btnFindSafePlaces = findViewById(R.id.btnFindSafePlaces);
        btnSeedNearby = findViewById(R.id.btnSeedNearby);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        FirebaseDatabase db = FirebaseDatabase.getInstance();
        safePlacesRef = db.getReference(NearbySeedHelper.NODE_SAFE_PLACES);
        dangerZonesRef = db.getReference(NearbySeedHelper.NODE_DANGER_ZONES);

        try {
            Bundle metaData = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA).metaData;
            String apiKey = metaData != null ? metaData.getString("com.google.android.geo.API_KEY") : null;
            if (apiKey != null && !apiKey.isEmpty() && !Places.isInitialized()) {
                Places.initialize(getApplicationContext(), apiKey);
            }
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Failed to load meta-data, NameNotFound: " + e.getMessage());
        }

        if (Places.isInitialized()) {
            placesClient = Places.createClient(this);
        }

        Bundle mapViewBundle = savedInstanceState != null ? savedInstanceState.getBundle(MAPVIEW_BUNDLE_KEY) : null;
        mapView.onCreate(mapViewBundle);
        mapView.getMapAsync(this);

        btnFindSafePlaces.setOnClickListener(v -> fetchNearbySafePlaces());
        btnSeedNearby.setOnClickListener(v -> seedAroundUserLocation());
    }

    @Override
    public void onMapReady(@NonNull GoogleMap map) {
        googleMap = map;
        enableMyLocation();
        attachDatabaseListeners();
        NearbySeedHelper.seedIfEmpty(this, fusedLocationClient, (success, lat, lon, safeCount, dangerCount) -> {
            if (success && (safeCount > 0 || dangerCount > 0) && googleMap != null && !cameraCentered) {
                googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), 15f));
            }
        });
    }

    private void seedAroundUserLocation() {
        btnSeedNearby.setEnabled(false);
        Toast.makeText(this, "Seeding nearby safe & danger locations...", Toast.LENGTH_SHORT).show();
        NearbySeedHelper.seedAroundCurrentLocation(this, fusedLocationClient, true,
                (success, centerLat, centerLon, safeCount, dangerCount) -> {
                    btnSeedNearby.setEnabled(true);
                    if (success && googleMap != null) {
                        googleMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(centerLat, centerLon), 15f));
                    }
                });
    }

    @SuppressLint("MissingPermission")
    private void enableMyLocation() {
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST_CODE);
            return;
        }
        if (googleMap != null) {
            googleMap.setMyLocationEnabled(true);
        }
        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            if (location != null && googleMap != null && !cameraCentered) {
                cameraCentered = true;
                LatLng userLocation = new LatLng(location.getLatitude(), location.getLongitude());
                googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(userLocation, 15f));
            }
        });
    }

    private void attachDatabaseListeners() {
        ValueEventListener refreshListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                refreshDatabaseOverlays();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Database sync error: " + error.getMessage());
            }
        };
        safePlacesListener = refreshListener;
        dangerZonesListener = refreshListener;
        safePlacesRef.addValueEventListener(safePlacesListener);
        dangerZonesRef.addValueEventListener(dangerZonesListener);
    }

    private void refreshDatabaseOverlays() {
        if (googleMap == null) {
            return;
        }
        safePlacesRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot safeSnap) {
                dangerZonesRef.addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot dangerSnap) {
                        renderDatabaseMarkers(safeSnap, dangerSnap);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                    }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
            }
        });
    }

    private void renderDatabaseMarkers(DataSnapshot safeSnap, DataSnapshot dangerSnap) {
        if (googleMap == null) {
            return;
        }
        for (Marker marker : dbMarkers) {
            marker.remove();
        }
        dbMarkers.clear();
        for (Circle circle : dbCircles) {
            circle.remove();
        }
        dbCircles.clear();

        for (DataSnapshot ds : safeSnap.getChildren()) {
            SafePlace place = ds.getValue(SafePlace.class);
            if (place == null || !EmergencyMessageFormatter.hasValidCoordinates(
                    place.getLatitude(), place.getLongitude())) {
                continue;
            }
            LatLng pos = new LatLng(place.getLatitude(), place.getLongitude());
            dbCircles.add(googleMap.addCircle(new CircleOptions()
                    .center(pos)
                    .radius(100)
                    .strokeWidth(3f)
                    .strokeColor(0xFF00897B)
                    .fillColor(0x3300897B)));
            Marker marker = googleMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title(place.getName() != null ? place.getName() : "Safe Place")
                    .snippet(place.getNotes())
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)));
            if (marker != null) {
                dbMarkers.add(marker);
            }
        }

        for (DataSnapshot ds : dangerSnap.getChildren()) {
            Double lat = ds.child("latitude").getValue(Double.class);
            Double lng = ds.child("longitude").getValue(Double.class);
            String status = ds.child("status").getValue(String.class);
            if (lat == null || lng == null || "rejected".equalsIgnoreCase(status)) {
                continue;
            }
            String desc = ds.child("description").getValue(String.class);
            LatLng pos = new LatLng(lat, lng);
            boolean isPending = "pending".equalsIgnoreCase(status);
            dbCircles.add(googleMap.addCircle(new CircleOptions()
                    .center(pos)
                    .radius(100)
                    .strokeWidth(3f)
                    .strokeColor(isPending ? 0xFFF57C00 : 0xFFD32F2F)
                    .fillColor(isPending ? 0x33F57C00 : 0x44E53935)));
            Marker marker = googleMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title(desc != null ? desc : "Danger Zone")
                    .snippet(isPending ? "Danger Zone (Pending Review)" : "Danger Zone")
                    .icon(BitmapDescriptorFactory.defaultMarker(
                            isPending ? BitmapDescriptorFactory.HUE_ORANGE : BitmapDescriptorFactory.HUE_RED)));
            if (marker != null) {
                dbMarkers.add(marker);
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void fetchNearbySafePlaces() {
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            Toast.makeText(this, "Location permission required!", Toast.LENGTH_SHORT).show();
            enableMyLocation();
            return;
        }
        refreshDatabaseOverlays();

        if (placesClient == null) {
            Toast.makeText(this, "Showing saved safe places & danger zones", Toast.LENGTH_SHORT).show();
            return;
        }

        FindCurrentPlaceRequest request = FindCurrentPlaceRequest.newInstance(Arrays.asList(
                Place.Field.NAME, Place.Field.LAT_LNG, Place.Field.TYPES
        ));

        Task<FindCurrentPlaceResponse> placeResponseTask = placesClient.findCurrentPlace(request);
        placeResponseTask.addOnSuccessListener(response -> {
            for (Marker marker : placesMarkers) {
                marker.remove();
            }
            placesMarkers.clear();
            int added = 0;
            for (PlaceLikelihood likelihood : response.getPlaceLikelihoods()) {
                Place place = likelihood.getPlace();
                if (place.getLatLng() != null && isSafePlace(place)) {
                    Marker m = googleMap.addMarker(new MarkerOptions()
                            .position(place.getLatLng())
                            .title(place.getName())
                            .snippet("Google Places Safe Spot")
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)));
                    if (m != null) {
                        placesMarkers.add(m);
                        added++;
                    }
                }
            }
            if (added == 0) {
                Toast.makeText(this, "Showing database safe places & danger zones", Toast.LENGTH_SHORT).show();
            }
        }).addOnFailureListener(exception -> {
            Log.e(TAG, "Error fetching Google Places", exception);
            Toast.makeText(this, "Showing database safe places & danger zones", Toast.LENGTH_SHORT).show();
        });
    }

    private boolean isSafePlace(Place place) {
        List<Place.Type> safePlaceTypes = Arrays.asList(
                Place.Type.HOSPITAL,
                Place.Type.POLICE,
                Place.Type.LOCAL_GOVERNMENT_OFFICE);

        return place.getTypes() != null && place.getTypes().stream().anyMatch(safePlaceTypes::contains);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE && EmergencyLocationHelper.hasLocationPermission(this)) {
            enableMyLocation();
        }
    }

    @Override
    protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override
    protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override
    protected void onStop() { super.onStop(); mapView.onStop(); }
    @Override
    protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override
    protected void onDestroy() {
        if (safePlacesRef != null && safePlacesListener != null) {
            safePlacesRef.removeEventListener(safePlacesListener);
        }
        if (dangerZonesRef != null && dangerZonesListener != null) {
            dangerZonesRef.removeEventListener(dangerZonesListener);
        }
        mapView.onDestroy();
        super.onDestroy();
    }
    @Override
    public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
}
