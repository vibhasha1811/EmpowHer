package com.example.woshield;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.crypto.AEADBadTagException;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ReliabilityAndSafetyTests {

    @Test
    public void alertRetryPolicy_follows2sTo64sExponentialBackoff() {
        assertEquals(2_000L, AlertRetryPolicy.getBackoffDelayMs(0));
        assertEquals(4_000L, AlertRetryPolicy.getBackoffDelayMs(1));
        assertEquals(8_000L, AlertRetryPolicy.getBackoffDelayMs(2));
        assertEquals(16_000L, AlertRetryPolicy.getBackoffDelayMs(3));
        assertEquals(32_000L, AlertRetryPolicy.getBackoffDelayMs(4));
        assertEquals(64_000L, AlertRetryPolicy.getBackoffDelayMs(5));
        assertEquals(64_000L, AlertRetryPolicy.getBackoffDelayMs(10));

        assertTrue(AlertRetryPolicy.shouldRetry(0));
        assertTrue(AlertRetryPolicy.shouldRetry(5));
        assertFalse(AlertRetryPolicy.shouldRetry(6));
    }

    @Test
    public void encryptedAlertQueue_encryptsWithAes256GcmAndDetectsTampering() throws Exception {
        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(256);
        SecretKey key = keyGen.generateKey();

        EmergencyAlertRecord record = new EmergencyAlertRecord();
        record.alertId = "alert_12345";
        record.ackToken = "secretOneTimeToken";
        record.reason = "Quick SOS Triggered";
        record.latitude = 18.46225;
        record.longitude = 73.864972;
        record.hasLocation = true;
        record.createdAtMs = 1700000000000L;
        record.expiresAtMs = LocationRetentionManager.computeExpiryTimestamp(record.createdAtMs);

        String plainJson = record.toJson();
        String cipher1 = EncryptedAlertQueue.encryptWithKey(plainJson, key);
        String cipher2 = EncryptedAlertQueue.encryptWithKey(plainJson, key);

        assertFalse(cipher1.contains("secretOneTimeToken"));
        assertFalse(cipher1.contains("18.46225"));
        assertNotEquals("Each encryption must use a fresh random IV", cipher1, cipher2);

        String decryptedJson = EncryptedAlertQueue.decryptWithKey(cipher1, key);
        EmergencyAlertRecord restored = EmergencyAlertRecord.fromJson(decryptedJson);
        assertEquals(record.alertId, restored.alertId);
        assertEquals(record.ackToken, restored.ackToken);
        assertEquals(record.latitude, restored.latitude, 0.000001);
        assertEquals(record.longitude, restored.longitude, 0.000001);

        // Tampering with ciphertext must fail GCM authentication.
        char lastChar = cipher1.charAt(cipher1.length() - 2);
        String tampered = cipher1.substring(0, cipher1.length() - 2)
                + (lastChar == 'A' ? 'B' : 'A')
                + cipher1.substring(cipher1.length() - 1);
        try {
            EncryptedAlertQueue.decryptWithKey(tampered, key);
            fail("Expected tampered AES-GCM payload to fail verification");
        } catch (AEADBadTagException expected) {
            // Expected GCM auth tag failure
        }
    }

    @Test
    public void escalationPlan_routesTieredContactsAnd112() {
        List<String> contacts = Arrays.asList("9876543210", "9123456789", "9000011111");

        assertEquals(Collections.singletonList("9876543210"),
                EscalationPlan.getRecipientsForLevel(contacts, EscalationPlan.LEVEL_PRIMARY));
        assertEquals(Arrays.asList("9123456789", "9000011111"),
                EscalationPlan.getRecipientsForLevel(contacts, EscalationPlan.LEVEL_SECONDARY));
        assertEquals(Collections.singletonList("112"),
                EscalationPlan.getRecipientsForLevel(contacts, EscalationPlan.LEVEL_EMERGENCY_112));

        List<String> singleContact = Collections.singletonList("9876543210");
        assertEquals(Collections.singletonList("9876543210"),
                EscalationPlan.getRecipientsForLevel(singleContact, EscalationPlan.LEVEL_SECONDARY));
    }

    @Test
    public void locationRetentionManager_expiresExactlyAt24Hours() {
        long created = 1_700_000_000_000L;
        long before24h = created + LocationRetentionManager.RETENTION_WINDOW_MS - 1_000L;
        long at24h = created + LocationRetentionManager.RETENTION_WINDOW_MS;

        assertFalse(LocationRetentionManager.isExpired(created, before24h));
        assertTrue(LocationRetentionManager.isExpired(created, at24h));
        assertTrue(LocationRetentionManager.isExpiredByExpiresAt(at24h, created, at24h));
        assertFalse(LocationRetentionManager.isExpiredByExpiresAt(at24h, created, before24h));
        assertEquals(0L, LocationRetentionManager.parseTimestampMillis("not-a-number"));
    }

    @Test
    public void duressPinManager_distinguishesSafeCancelDuressAndInvalid() {
        String safeHash = DuressPinManager.hashPin("1234");
        String duressHash = DuressPinManager.hashPin("9999");

        assertEquals(DuressPinManager.PinResult.SAFE_CANCEL,
                DuressPinManager.evaluatePinHashes("1234", safeHash, duressHash));
        assertEquals(DuressPinManager.PinResult.DURESS_TRIGGER,
                DuressPinManager.evaluatePinHashes("9999", safeHash, duressHash));
        assertEquals(DuressPinManager.PinResult.INVALID,
                DuressPinManager.evaluatePinHashes("0000", safeHash, duressHash));
        assertEquals(DuressPinManager.PinResult.INVALID,
                DuressPinManager.evaluatePinHashes("12", safeHash, duressHash));

        assertTrue(DuressPinManager.isValidPinFormat("123456"));
        assertFalse(DuressPinManager.isValidPinFormat("abcd"));
    }

    @Test
    public void emergencyMessageFormatter_includesOneTimeAckUrl() {
        String ackUrl = EmergencyMessageFormatter.buildSecureAckUrl("abcToken123");
        assertEquals("https://empowher-c7f43.web.app/ack.html?token=abcToken123", ackUrl);

        String sms = EmergencyMessageFormatter.buildEmergencyMessage(
                "EMERGENCY SOS ALERT!",
                "Quick SOS",
                null,
                18.46225,
                73.864972,
                true,
                null,
                ackUrl
        );
        assertTrue(sms.contains("Confirm Help (Browser): https://empowher-c7f43.web.app/ack.html?token=abcToken123"));
    }
}
