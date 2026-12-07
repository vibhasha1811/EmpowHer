package com.example.woshield;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypts emergency alert payloads with AES-256-GCM before local persistence
 * so alerts survive connectivity loss or app restarts without exposing plain-text coordinates.
 */
public final class EncryptedAlertQueue {

    private static final String TAG = "EncryptedAlertQueue";
    private static final String PREFS_NAME = "woshield_encrypted_alert_queue";
    private static final String KEYSTORE_ALIAS = "woshield_alert_aes256_key";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;

    private EncryptedAlertQueue() {
    }

    /**
     * Encrypts UTF-8 plaintext using AES-256-GCM with a fresh random 12-byte IV.
     * Output format: Base64(4-byte IV length | IV | ciphertext+tag) using java.util.Base64 (JVM testable).
     */
    public static String encryptWithKey(String plainText, SecretKey key) throws Exception {
        if (plainText == null || key == null) {
            throw new IllegalArgumentException("Plaintext and SecretKey are required");
        }
        byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
        byte[] cipherBytes = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

        ByteBuffer buffer = ByteBuffer.allocate(4 + iv.length + cipherBytes.length);
        buffer.putInt(iv.length);
        buffer.put(iv);
        buffer.put(cipherBytes);
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    /**
     * Decrypts a payload previously produced by {@link #encryptWithKey(String, SecretKey)}.
     */
    public static String decryptWithKey(String encodedCipherText, SecretKey key) throws Exception {
        if (encodedCipherText == null || key == null) {
            throw new IllegalArgumentException("Ciphertext and SecretKey are required");
        }
        byte[] decoded = Base64.getDecoder().decode(encodedCipherText);
        ByteBuffer buffer = ByteBuffer.wrap(decoded);
        int ivLen = buffer.getInt();
        if (ivLen < 12 || ivLen > 32 || ivLen > buffer.remaining()) {
            throw new IllegalArgumentException("Invalid IV length in encrypted alert payload");
        }
        byte[] iv = new byte[ivLen];
        buffer.get(iv);
        byte[] cipherBytes = new byte[buffer.remaining()];
        buffer.get(cipherBytes);

        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
        byte[] plainBytes = cipher.doFinal(cipherBytes);
        return new String(plainBytes, StandardCharsets.UTF_8);
    }

    /**
     * Note: AndroidKeyStore generates the random IV automatically on ENCRYPT_MODE when
     * randomizedEncryptionRequired is true (default). This helper accommodates AndroidKeyStore.
     */
    private static String encryptForAndroidKeyStore(String plainText, SecretKey key) throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        byte[] cipherBytes = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

        ByteBuffer buffer = ByteBuffer.allocate(4 + iv.length + cipherBytes.length);
        buffer.putInt(iv.length);
        buffer.put(iv);
        buffer.put(cipherBytes);
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    private static SecretKey getOrCreateAndroidKeyStoreKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);
        if (keyStore.containsAlias(KEYSTORE_ALIAS)) {
            KeyStore.Entry entry = keyStore.getEntry(KEYSTORE_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }

        KeyGenerator keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        keyGenerator.init(spec);
        return keyGenerator.generateKey();
    }

    public static boolean saveEncrypted(Context context, EmergencyAlertRecord record) {
        if (context == null || record == null || record.alertId == null) {
            return false;
        }
        try {
            SecretKey key = getOrCreateAndroidKeyStoreKey();
            String encrypted = encryptForAndroidKeyStore(record.toJson(), key);
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return prefs.edit().putString(record.alertId, encrypted).commit();
        } catch (Exception e) {
            Log.e(TAG, "Failed to encrypt alert locally: " + e.getMessage(), e);
            return false;
        }
    }

    public static List<EmergencyAlertRecord> loadAll(Context context) {
        List<EmergencyAlertRecord> results = new ArrayList<>();
        if (context == null) {
            return results;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Map<String, ?> allEntries = prefs.getAll();
        if (allEntries.isEmpty()) {
            return results;
        }
        try {
            SecretKey key = getOrCreateAndroidKeyStoreKey();
            long now = System.currentTimeMillis();
            for (Map.Entry<String, ?> entry : allEntries.entrySet()) {
                if (!(entry.getValue() instanceof String)) {
                    continue;
                }
                try {
                    String json = decryptWithKey((String) entry.getValue(), key);
                    EmergencyAlertRecord record = EmergencyAlertRecord.fromJson(json);
                    if (record != null) {
                        if (LocationRetentionManager.isExpired(record.createdAtMs, now)) {
                            remove(context, entry.getKey());
                        } else {
                            results.add(record);
                        }
                    }
                } catch (Exception itemEx) {
                    Log.w(TAG, "Removing unreadable encrypted alert " + entry.getKey(), itemEx);
                    remove(context, entry.getKey());
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to load encrypted alert queue: " + e.getMessage(), e);
        }
        return results;
    }

    public static EmergencyAlertRecord loadById(Context context, String alertId) {
        if (context == null || alertId == null) {
            return null;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String encoded = prefs.getString(alertId, null);
        if (encoded == null) {
            return null;
        }
        try {
            SecretKey key = getOrCreateAndroidKeyStoreKey();
            return EmergencyAlertRecord.fromJson(decryptWithKey(encoded, key));
        } catch (Exception e) {
            Log.e(TAG, "Failed to decrypt alert " + alertId, e);
            return null;
        }
    }

    public static void remove(Context context, String alertId) {
        if (context == null || alertId == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().remove(alertId).apply();
    }
}
