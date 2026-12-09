package com.example.woshield;

import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

import java.util.Locale;

/**
 * Implements 5-second cancel countdown, 10-second safety check-in, and Duress PIN silent SOS.
 */
public class SosConfirmationActivity extends AppCompatActivity {

    public static final String EXTRA_MODE = "extra_mode";
    public static final String EXTRA_REASON = "extra_reason";
    public static final String EXTRA_DETAILS = "extra_details";
    public static final String EXTRA_AUDIO_URL = "extra_audio_url";

    public static final String MODE_CANCEL_5S = "cancel_5s";
    public static final String MODE_CHECK_10S = "check_10s";

    private TextView tvConfirmBadge, tvConfirmTitle, tvConfirmSubtitle, tvConfirmSeconds, tvPinHint;
    private TextInputEditText etSafetyPin;
    private MaterialButton btnVerifyPinAction, btnSendSosNow;

    private CountDownTimer timer;
    private FusedLocationProviderClient fusedLocationClient;
    private String mode;
    private String reason;
    private String details;
    private String audioUrl;
    private boolean dispatched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sos_confirmation);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        tvConfirmBadge = findViewById(R.id.tv_confirm_badge);
        tvConfirmTitle = findViewById(R.id.tv_confirm_title);
        tvConfirmSubtitle = findViewById(R.id.tv_confirm_subtitle);
        tvConfirmSeconds = findViewById(R.id.tv_confirm_seconds);
        tvPinHint = findViewById(R.id.tv_pin_hint);
        etSafetyPin = findViewById(R.id.et_safety_pin);
        btnVerifyPinAction = findViewById(R.id.btn_verify_pin_action);
        btnSendSosNow = findViewById(R.id.btn_send_sos_now);

        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (mode == null) mode = MODE_CANCEL_5S;
        reason = getIntent().getStringExtra(EXTRA_REASON);
        details = getIntent().getStringExtra(EXTRA_DETAILS);
        audioUrl = getIntent().getStringExtra(EXTRA_AUDIO_URL);

        boolean isCheck10s = MODE_CHECK_10S.equals(mode);
        long countdownMs = isCheck10s ? 10_000L : 5_000L;

        if (isCheck10s) {
            tvConfirmBadge.setText("10s SAFETY CHECK-IN");
            tvConfirmTitle.setText("Are You Safe?");
            tvConfirmSubtitle.setText("Enter your Safe PIN within 10s to confirm safety, or Duress PIN to silently trigger SOS.");
            btnVerifyPinAction.setText("I Am Safe (Verify PIN)");
        } else {
            tvConfirmBadge.setText("5s CANCEL WINDOW");
            tvConfirmTitle.setText("Dispatching SOS Alert");
            tvConfirmSubtitle.setText("Cancel within 5s using your Safe PIN to prevent false alarms, or use Duress PIN to fake-cancel.");
            btnVerifyPinAction.setText("Cancel SOS (Verify PIN)");
        }

        if (DuressPinManager.hasCustomPins(this)) {
            tvPinHint.setText("Enter your configured Safe PIN or Duress PIN");
        }

        btnVerifyPinAction.setOnClickListener(v -> handlePinEntry());
        btnSendSosNow.setOnClickListener(v -> triggerAlertNow(false, "Immediate SOS Triggered"));

        startCountdown(countdownMs);
    }

    private void startCountdown(long durationMs) {
        if (timer != null) timer.cancel();
        timer = new CountDownTimer(durationMs, 250) {
            @Override
            public void onTick(long millisUntilFinished) {
                long secs = (millisUntilFinished + 999) / 1000;
                tvConfirmSeconds.setText(String.format(Locale.US, "%d", secs));
            }

            @Override
            public void onFinish() {
                tvConfirmSeconds.setText("0");
                String autoReason = MODE_CHECK_10S.equals(mode)
                        ? "No Response to 10s Safety Check"
                        : (reason != null ? reason : "Quick SOS Triggered");
                triggerAlertNow(false, autoReason);
            }
        }.start();
    }

    private void handlePinEntry() {
        String entered = etSafetyPin.getText() != null ? etSafetyPin.getText().toString().trim() : "";
        DuressPinManager.PinResult result = DuressPinManager.verifyPin(this, entered);

        if (result == DuressPinManager.PinResult.SAFE_CANCEL) {
            if (timer != null) timer.cancel();
            dispatched = true;
            Toast.makeText(this, "Safety confirmed — alert cancelled.", Toast.LENGTH_SHORT).show();
            finish();
        } else if (result == DuressPinManager.PinResult.DURESS_TRIGGER) {
            // Duress PIN: Calmly appear to cancel on screen while silently dispatching SOS!
            if (timer != null) timer.cancel();
            Toast.makeText(this, "Safety confirmed — alert cancelled.", Toast.LENGTH_SHORT).show();
            triggerAlertNow(true, "DURESS PIN SILENT SOS");
        } else {
            etSafetyPin.setError("Invalid PIN (enter 4-6 digits)");
            Toast.makeText(this, "Incorrect PIN", Toast.LENGTH_SHORT).show();
        }
    }

    private void triggerAlertNow(boolean silentDuress, String effectiveReason) {
        if (dispatched) return;
        dispatched = true;
        if (timer != null) timer.cancel();

        String alertHeader = silentDuress ? "SILENT DURESS SOS ALERT!" : "EMERGENCY SOS ALERT!";
        String alertDetails = silentDuress
                ? "User entered Duress PIN under coercion"
                : details;

        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            boolean hasLocation = location != null;
            double lat = hasLocation ? location.getLatitude() : 0.0;
            double lon = hasLocation ? location.getLongitude() : 0.0;

            ReliableAlertDispatcher.dispatchEmergencyAlert(
                    getApplicationContext(),
                    alertHeader,
                    effectiveReason,
                    alertDetails,
                    lat,
                    lon,
                    hasLocation,
                    audioUrl,
                    (record, smsResult, usedSmsFailover) -> {
                        if (!silentDuress) {
                            String msg;
                            if (smsResult.permissionMissing) {
                                msg = "Saved encrypted alert; grant SMS permission for SMS failover.";
                            } else if (smsResult.noContacts) {
                                msg = "Alert saved encrypted & logged; add contacts for SMS alerts.";
                            } else if (smsResult.hasQueuedAny()) {
                                msg = usedSmsFailover
                                        ? "Offline/Failover SOS sent to Level 1 contact!"
                                        : "SOS sent with browser confirmation link!";
                            } else {
                                msg = "Alert saved encrypted & retrying automatically (2s-64s).";
                            }
                            Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show();
                        }
                    }
            );
        });

        if (!silentDuress) {
            Intent statusIntent = new Intent(this, AlertStatusActivity.class);
            startActivity(statusIntent);
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (timer != null) timer.cancel();
    }
}
