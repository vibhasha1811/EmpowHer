package com.example.woshield;

import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.util.Locale;

public class FakeCallActivity extends AppCompatActivity {

    private MediaPlayer mediaPlayer;
    private ImageView sirenPlayButton;
    private TextView tvSirenStatus;
    private MaterialButton btnSimulateCall;

    private Ringtone fakeRingtone;
    private final Handler callHandler = new Handler(Looper.getMainLooper());
    private Runnable callTimerRunnable;
    private int callSeconds = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fake_call);

        sirenPlayButton = findViewById(R.id.siren_play);
        tvSirenStatus = findViewById(R.id.tv_siren_status);
        btnSimulateCall = findViewById(R.id.btn_simulate_call);
        mediaPlayer = MediaPlayer.create(this, R.raw.siren);

        sirenPlayButton.setOnClickListener(v -> {
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    sirenPlayButton.setImageResource(R.drawable.siren_play);
                    if (tvSirenStatus != null) tvSirenStatus.setText("TAP FOR LOUD SIREN");
                } else {
                    mediaPlayer.start();
                    sirenPlayButton.setImageResource(R.drawable.siren_stop);
                    if (tvSirenStatus != null) tvSirenStatus.setText("SIREN ACTIVE • TAP TO STOP");
                }
            }
        });

        if (btnSimulateCall != null) {
            btnSimulateCall.setOnClickListener(v -> showSimulatedIncomingCall());
        }
    }

    private void showSimulatedIncomingCall() {
        stopFakeRingtone();
        callSeconds = 0;
        Uri ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (ringtoneUri != null) {
            fakeRingtone = RingtoneManager.getRingtone(getApplicationContext(), ringtoneUri);
            if (fakeRingtone != null) {
                fakeRingtone.play();
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Incoming Call • Mom")
                .setMessage("Mobile  +91 98765 43210\nRinging...")
                .setCancelable(false)
                .setPositiveButton("Answer", null)
                .setNegativeButton("End / Decline", (d, w) -> stopFakeRingtone())
                .create();

        dialog.setOnShowListener(dlg -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                stopFakeRingtone();
                v.setEnabled(false);
                callTimerRunnable = new Runnable() {
                    @Override
                    public void run() {
                        if (!dialog.isShowing()) return;
                        callSeconds++;
                        int mins = callSeconds / 60;
                        int secs = callSeconds % 60;
                        dialog.setMessage(String.format(Locale.US,
                                "Connected • %02d:%02d\n\"Hey, I'm just two minutes away, stay on the line.\"",
                                mins, secs));
                        callHandler.postDelayed(this, 1000L);
                    }
                };
                callHandler.post(callTimerRunnable);
            });
        });

        dialog.setOnDismissListener(d -> stopFakeRingtone());
        dialog.show();
    }

    private void stopFakeRingtone() {
        if (callTimerRunnable != null) {
            callHandler.removeCallbacks(callTimerRunnable);
        }
        if (fakeRingtone != null && fakeRingtone.isPlaying()) {
            fakeRingtone.stop();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopFakeRingtone();
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }
}
