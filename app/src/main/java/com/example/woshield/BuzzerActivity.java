package com.example.woshield;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BuzzerActivity extends AppCompatActivity {
    private static final int PERMISSION_REQUEST_CODE = 103;

    private FusedLocationProviderClient fusedLocationClient;
    private List<String> emergencyNumbers;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable alertRunnable;
    private boolean isAlertScheduled = false;

    private ExtendedFloatingActionButton sosButton;
    private View pulseView;
    private TextView tvStatus, tvCountdown, tvEmergencyNumber;
    private ObjectAnimator pulseAnimator;
    private CountDownTimer countDownTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_buzzer);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        emergencyNumbers = new ArrayList<>();

        sosButton = findViewById(R.id.btn_sos);
        pulseView = findViewById(R.id.pulseView);
        tvStatus = findViewById(R.id.tv_status);
        tvCountdown = findViewById(R.id.tv_countdown);
        tvEmergencyNumber = findViewById(R.id.tv_emergency_number);

        loadEmergencyContacts();
        updateContactsDisplay();

        sosButton.setOnClickListener(v -> {
            if (isAlertScheduled) {
                cancelEmergencyAlert();
            } else {
                loadEmergencyContacts();
                updateContactsDisplay();
                if (emergencyNumbers.isEmpty()) {
                    Toast.makeText(this, "Please add emergency contacts first!", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(this, EmergencyContactActivity.class));
                } else if (!SmsHelper.hasSmsPermission(this)) {
                    requestAlertPermissions();
                } else {
                    promptDelayTime();
                }
            }
        });

        startIdlePulse();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadEmergencyContacts();
        updateContactsDisplay();
    }

    private void loadEmergencyContacts() {
        emergencyNumbers.clear();
        emergencyNumbers.addAll(SmsHelper.getSavedEmergencyNumbers(this));
    }

    private void updateContactsDisplay() {
        if (emergencyNumbers.isEmpty()) {
            tvEmergencyNumber.setText("No Contacts Added");
        } else if (emergencyNumbers.size() == 1) {
            tvEmergencyNumber.setText("1 Contact Secured");
        } else {
            tvEmergencyNumber.setText(emergencyNumbers.size() + " Contacts Secured");
        }
    }

    private void requestAlertPermissions() {
        List<String> needed = new ArrayList<>();
        if (!SmsHelper.hasSmsPermission(this)) {
            needed.add(Manifest.permission.SEND_SMS);
        }
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERMISSION_REQUEST_CODE);
        }
    }

    private void promptDelayTime() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Safety Delay");
        builder.setMessage("Set countdown for emergency alert (minutes):");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText("1");
        builder.setView(input);

        builder.setPositiveButton("Set Timer", (dialog, which) -> {
            String delayStr = input.getText().toString().trim();
            if (delayStr.isEmpty()) {
                Toast.makeText(this, "Enter minutes (1 - 1440)", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int delayMinutes = Integer.parseInt(delayStr);
                if (delayMinutes < 1 || delayMinutes > 1440) {
                    Toast.makeText(this, "Enter a delay between 1 and 1440 minutes", Toast.LENGTH_SHORT).show();
                    return;
                }
                scheduleAlert(delayMinutes * 60000L);
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Enter a valid number of minutes", Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void scheduleAlert(long delayMillis) {
        isAlertScheduled = true;
        sosButton.setText("CANCEL");
        tvStatus.setText("ALERT SCHEDULED");
        startActivePulse();

        alertRunnable = this::triggerEmergencyAlert;
        handler.postDelayed(alertRunnable, delayMillis);

        if (countDownTimer != null) countDownTimer.cancel();
        countDownTimer = new CountDownTimer(delayMillis, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                int minutes = (int) (millisUntilFinished / 1000) / 60;
                int seconds = (int) (millisUntilFinished / 1000) % 60;
                tvCountdown.setText(String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds));
            }

            @Override
            public void onFinish() {
                tvCountdown.setText("00:00");
            }
        }.start();
    }

    private void cancelEmergencyAlert() {
        if (alertRunnable != null) handler.removeCallbacks(alertRunnable);
        if (countDownTimer != null) countDownTimer.cancel();
        isAlertScheduled = false;
        sosButton.setText("SOS");
        tvStatus.setText("READY TO PROTECT");
        tvCountdown.setText("");
        startIdlePulse();
        Toast.makeText(this, "Alert canceled", Toast.LENGTH_SHORT).show();
    }

    public void triggerEmergencyAlert() {
        isAlertScheduled = false;
        sosButton.setText("SOS");
        tvStatus.setText("DISPATCHING ALERT...");
        tvCountdown.setText("");
        startIdlePulse();
        getLastLocationAndSendAlert();
    }

    private void startIdlePulse() {
        if (pulseAnimator != null) pulseAnimator.cancel();
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
                pulseView,
                PropertyValuesHolder.ofFloat("scaleX", 1.0f, 1.2f),
                PropertyValuesHolder.ofFloat("scaleY", 1.0f, 1.2f),
                PropertyValuesHolder.ofFloat("alpha", 0.5f, 0.0f)
        );
        pulseAnimator.setDuration(2000);
        pulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        pulseAnimator.start();
    }

    private void startActivePulse() {
        if (pulseAnimator != null) pulseAnimator.cancel();
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
                pulseView,
                PropertyValuesHolder.ofFloat("scaleX", 1.0f, 1.5f),
                PropertyValuesHolder.ofFloat("scaleY", 1.0f, 1.5f),
                PropertyValuesHolder.ofFloat("alpha", 0.8f, 0.0f)
        );
        pulseAnimator.setDuration(800);
        pulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        pulseAnimator.start();
    }

    private void getLastLocationAndSendAlert() {
        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            boolean hasLocation = location != null;
            double lat = hasLocation ? location.getLatitude() : 0.0;
            double lon = hasLocation ? location.getLongitude() : 0.0;

            ReliableAlertDispatcher.dispatchEmergencyAlert(
                    getApplicationContext(),
                    "TIMER EMERGENCY ALERT!",
                    "Safety Timer Expired",
                    null,
                    lat,
                    lon,
                    hasLocation,
                    null,
                    (record, result, usedSmsFailover) -> runOnUiThread(() -> {
                        if (result.permissionMissing) {
                            tvStatus.setText("ENCRYPTED • SMS PERM NEEDED");
                            Toast.makeText(this, "SMS permission denied. Grant SMS permission!", Toast.LENGTH_LONG).show();
                        } else if (result.noContacts) {
                            tvStatus.setText("NO CONTACTS SAVED");
                            Toast.makeText(this, "No emergency contacts saved!", Toast.LENGTH_LONG).show();
                        } else if (result.hasQueuedAny()) {
                            tvStatus.setText("ALERTS DISPATCHED • ESCALATING");
                            Toast.makeText(this,
                                    "Alert sent to Level 1 contact (60s escalation active).",
                                    Toast.LENGTH_LONG).show();
                        } else {
                            tvStatus.setText("ENCRYPTED • RETRYING (2s-64s)");
                            Toast.makeText(this, "Saved encrypted; retrying delivery automatically.", Toast.LENGTH_LONG).show();
                        }
                    })
            );
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (SmsHelper.hasSmsPermission(this)) {
                promptDelayTime();
            } else {
                Toast.makeText(this, "SMS permission is required to send emergency alerts.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (alertRunnable != null) handler.removeCallbacks(alertRunnable);
        if (countDownTimer != null) countDownTimer.cancel();
        if (pulseAnimator != null) pulseAnimator.cancel();
    }
}
