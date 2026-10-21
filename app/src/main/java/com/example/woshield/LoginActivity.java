package com.example.woshield;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.telephony.SmsManager;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class LoginActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 123;
    private EditText etEmail, etPassword;
    private Button btnLogin, btnOfflineSos;
    private TextView tvForgotPassword, tvRegister;
    private FirebaseAuth mAuth;
    private DatabaseReference mDatabase;
    private FusedLocationProviderClient fusedLocationClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (SessionManager.isLoggedIn(this)) {
            startActivity(SessionManager.createLandingIntent(this));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        btnOfflineSos = findViewById(R.id.btnOfflineSos);
        tvForgotPassword = findViewById(R.id.tvForgotPassword);
        tvRegister = findViewById(R.id.registerText);

        mAuth = FirebaseAuth.getInstance();
        mDatabase = FirebaseDatabase.getInstance().getReference();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        btnLogin.setOnClickListener(v -> loginUser());
        tvForgotPassword.setOnClickListener(v -> resetPassword());
        tvRegister.setOnClickListener(v -> goToSignup(v));
        
        btnOfflineSos.setOnClickListener(v -> handleOfflineSos());
    }

    private void handleOfflineSos() {
        if (SmsHelper.hasSmsPermission(this)) {
            triggerOfflineSos();
        } else {
            requestPermissions();
        }
    }

    private void triggerOfflineSos() {
        List<String> contacts = SmsHelper.getSavedEmergencyNumbers(this);
        if (contacts.isEmpty()) {
            Toast.makeText(this, "No emergency contacts found locally! Sign in to add contacts.", Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(this, "Fetching location & sending Offline SOS...", Toast.LENGTH_SHORT).show();
        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> sendOfflineAlerts(location));
    }

    private void sendOfflineAlerts(Location location) {
        boolean hasLocation = location != null;
        double lat = hasLocation ? location.getLatitude() : 0.0;
        double lon = hasLocation ? location.getLongitude() : 0.0;

        ReliableAlertDispatcher.dispatchEmergencyAlert(
                getApplicationContext(),
                "OFFLINE EMERGENCY ALERT!",
                "Offline SOS Triggered",
                null,
                lat,
                lon,
                hasLocation,
                null,
                (record, result, usedSmsFailover) -> runOnUiThread(() -> {
                    if (result.permissionMissing) {
                        Toast.makeText(this, "SMS permission denied. Cannot send SOS.", Toast.LENGTH_SHORT).show();
                    } else if (result.noContacts) {
                        Toast.makeText(this, "No emergency contacts found locally!", Toast.LENGTH_LONG).show();
                    } else if (result.hasQueuedAny()) {
                        Toast.makeText(this,
                                "Offline SOS sent to Level 1 contact (60s escalation active)!",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this,
                                "Saved encrypted locally; retrying automatically (2s-64s).",
                                Toast.LENGTH_LONG).show();
                    }
                })
        );
    }

    private void requestPermissions() {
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

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (SmsHelper.hasSmsPermission(this)) {
                triggerOfflineSos();
            } else {
                Toast.makeText(this, "SMS permission denied. Cannot send SOS.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void loginUser() {
        String email = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString().trim();

        if (TextUtils.isEmpty(email)) { etEmail.setError("Email required"); return; }
        if (TextUtils.isEmpty(password)) { etPassword.setError("Password required"); return; }

        String staticRole = StaticLoginHelper.authenticate(email, password);
        if (StaticLoginHelper.ROLE_ADMIN.equals(staticRole)) {
            SessionManager.saveSession(this, email, StaticLoginHelper.ROLE_ADMIN, SessionManager.AUTH_STATIC);
            Toast.makeText(this, "Admin Login Successful", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(LoginActivity.this, AdminDashboard.class));
            finish();
            return;
        }
        if (StaticLoginHelper.ROLE_USER.equals(staticRole)) {
            SessionManager.saveSession(this, email, StaticLoginHelper.ROLE_USER, SessionManager.AUTH_STATIC);
            Toast.makeText(this, "Login Successful!", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(LoginActivity.this, HomePage.class));
            finish();
            return;
        }

        mAuth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {
                        Toast.makeText(this, "Login Successful!", Toast.LENGTH_SHORT).show();
                        checkUserRole();
                    } else {
                        Toast.makeText(this, "Login Failed: " + task.getException().getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void checkUserRole() {
        FirebaseUser user = mAuth.getCurrentUser();
        if (user != null) {
            String userEmail = user.getEmail() != null ? user.getEmail() : "";
            mDatabase.child("Users").child(user.getUid()).addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    String role = snapshot.exists() ? snapshot.child("role").getValue(String.class) : null;
                    if (StaticLoginHelper.ROLE_ADMIN.equals(role)) {
                        SessionManager.saveSession(LoginActivity.this, userEmail, StaticLoginHelper.ROLE_ADMIN, SessionManager.AUTH_FIREBASE);
                        startActivity(new Intent(LoginActivity.this, AdminDashboard.class));
                    } else {
                        SessionManager.saveSession(LoginActivity.this, userEmail, StaticLoginHelper.ROLE_USER, SessionManager.AUTH_FIREBASE);
                        startActivity(new Intent(LoginActivity.this, HomePage.class));
                    }
                    finish();
                }
                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    SessionManager.saveSession(LoginActivity.this, userEmail, StaticLoginHelper.ROLE_USER, SessionManager.AUTH_FIREBASE);
                    Toast.makeText(LoginActivity.this, "Database Error", Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(LoginActivity.this, HomePage.class));
                    finish();
                }
            });
        }
    }

    private void resetPassword() {
        String email = etEmail.getText().toString().trim();
        if (TextUtils.isEmpty(email)) {
            Toast.makeText(this, "Enter email to reset password", Toast.LENGTH_SHORT).show();
            return;
        }
        mAuth.sendPasswordResetEmail(email)
                .addOnSuccessListener(aVoid -> Toast.makeText(this, "Reset link sent!", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e -> Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    public void goToSignup(View v) {
        startActivity(new Intent(this, SignupActivity.class));
    }
}
