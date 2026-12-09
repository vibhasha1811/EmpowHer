package com.example.woshield;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Manages Safe Cancel PIN and Duress PIN evaluation.
 * Entering the Duress PIN simulates cancellation while silently dispatching SOS.
 */
public final class DuressPinManager {

    public static final String DEFAULT_SAFE_PIN = "1234";
    public static final String DEFAULT_DURESS_PIN = "9999";

    private static final String PREFS_NAME = "woshield_security_pins";
    private static final String KEY_SAFE_PIN_HASH = "safe_pin_hash";
    private static final String KEY_DURESS_PIN_HASH = "duress_pin_hash";

    public enum PinResult {
        SAFE_CANCEL,
        DURESS_TRIGGER,
        INVALID
    }

    private DuressPinManager() {
    }

    public static boolean isValidPinFormat(String pin) {
        return pin != null && pin.trim().matches("[0-9]{4,6}");
    }

    public static String hashPin(String pin) {
        if (pin == null) {
            return "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(pin.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static PinResult evaluatePinHashes(String enteredPin, String safePinHash, String duressPinHash) {
        if (!isValidPinFormat(enteredPin)) {
            return PinResult.INVALID;
        }
        String enteredHash = hashPin(enteredPin);
        if (safePinHash != null && safePinHash.equals(enteredHash)) {
            return PinResult.SAFE_CANCEL;
        }
        if (duressPinHash != null && duressPinHash.equals(enteredHash)) {
            return PinResult.DURESS_TRIGGER;
        }
        return PinResult.INVALID;
    }

    public static boolean savePins(Context context, String safePin, String duressPin) {
        if (context == null || !isValidPinFormat(safePin) || !isValidPinFormat(duressPin)) {
            return false;
        }
        if (safePin.trim().equals(duressPin.trim())) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.edit()
                .putString(KEY_SAFE_PIN_HASH, hashPin(safePin))
                .putString(KEY_DURESS_PIN_HASH, hashPin(duressPin))
                .commit();
    }

    public static PinResult verifyPin(Context context, String enteredPin) {
        if (context == null) {
            return PinResult.INVALID;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String safeHash = prefs.getString(KEY_SAFE_PIN_HASH, hashPin(DEFAULT_SAFE_PIN));
        String duressHash = prefs.getString(KEY_DURESS_PIN_HASH, hashPin(DEFAULT_DURESS_PIN));
        return evaluatePinHashes(enteredPin, safeHash, duressHash);
    }

    public static boolean hasCustomPins(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.contains(KEY_SAFE_PIN_HASH) && prefs.contains(KEY_DURESS_PIN_HASH);
    }
}
