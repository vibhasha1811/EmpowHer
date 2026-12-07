package com.example.woshield;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fetches a fresh GPS fix with a bounded timeout and last-known location fallback
 * so emergency SOS alerts never stall indefinitely or silently drop when indoors.
 */
public final class EmergencyLocationHelper {

    private static final long LOCATION_TIMEOUT_MS = 4000L;

    public interface LocationResultListener {
        void onLocationFetched(@Nullable Location location);
    }

    private EmergencyLocationHelper() {
    }

    public static boolean hasLocationPermission(Context context) {
        if (context == null) {
            return false;
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    public static void fetchBestLocation(
            Context context,
            FusedLocationProviderClient fusedLocationClient,
            LocationResultListener listener) {
        if (listener == null) {
            return;
        }
        if (fusedLocationClient == null || !hasLocationPermission(context)) {
            listener.onLocationFetched(null);
            return;
        }

        final AtomicBoolean completed = new AtomicBoolean(false);
        final CancellationTokenSource cancellationTokenSource = new CancellationTokenSource();
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        final Runnable timeoutFallback = () -> {
            if (completed.get()) {
                return;
            }
            cancellationTokenSource.cancel();
            fallbackToLastLocation(fusedLocationClient, completed, listener);
        };
        mainHandler.postDelayed(timeoutFallback, LOCATION_TIMEOUT_MS);

        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellationTokenSource.getToken())
                .addOnSuccessListener(location -> {
                    mainHandler.removeCallbacks(timeoutFallback);
                    if (location != null) {
                        if (completed.compareAndSet(false, true)) {
                            listener.onLocationFetched(location);
                        }
                    } else {
                        fallbackToLastLocation(fusedLocationClient, completed, listener);
                    }
                })
                .addOnFailureListener(e -> {
                    mainHandler.removeCallbacks(timeoutFallback);
                    fallbackToLastLocation(fusedLocationClient, completed, listener);
                });
    }

    @SuppressLint("MissingPermission")
    private static void fallbackToLastLocation(
            FusedLocationProviderClient fusedLocationClient,
            AtomicBoolean completed,
            LocationResultListener listener) {
        if (completed.get()) {
            return;
        }
        fusedLocationClient.getLastLocation()
                .addOnSuccessListener(lastLocation -> {
                    if (completed.compareAndSet(false, true)) {
                        listener.onLocationFetched(lastLocation);
                    }
                })
                .addOnFailureListener(e -> {
                    if (completed.compareAndSet(false, true)) {
                        listener.onLocationFetched(null);
                    }
                });
    }
}
