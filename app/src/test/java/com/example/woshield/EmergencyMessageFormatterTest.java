package com.example.woshield;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EmergencyMessageFormatterTest {

    @Test
    public void normalizeDialableNumber_normalizesValidAndRejectsInvalid() {
        assertEquals("9876543210", EmergencyMessageFormatter.normalizeDialableNumber("9876543210"));
        assertEquals("9876543210", EmergencyMessageFormatter.normalizeDialableNumber(" 98765-43210 "));
        assertEquals("+919876543210", EmergencyMessageFormatter.normalizeDialableNumber("+91 (98765) 43210"));

        assertNull(EmergencyMessageFormatter.normalizeDialableNumber(null));
        assertNull(EmergencyMessageFormatter.normalizeDialableNumber(""));
        assertNull(EmergencyMessageFormatter.normalizeDialableNumber("12345"));
        assertNull(EmergencyMessageFormatter.normalizeDialableNumber("user@example.com"));
        assertNull(EmergencyMessageFormatter.normalizeDialableNumber("98765abcde"));
    }

    @Test
    public void extractValidNumbers_deduplicatesAndSkipsMalformedEntries() {
        String json = "["
                + "{\"name\":\"Mom\",\"number\":\"9876543210\"},"
                + "{\"name\":\"Mom Dup\",\"number\":\"98765 43210\"},"
                + "{\"name\":\"Sister\",\"number\":\"9123456789\"},"
                + "{\"name\":\"Bad\",\"number\":\"bad@mail.com\"},"
                + "{\"name\":\"Empty\",\"number\":\"\"}"
                + "]";

        List<String> expected = Arrays.asList("9876543210", "9123456789");
        assertEquals(expected, EmergencyMessageFormatter.extractValidNumbers(json));
    }

    @Test
    public void extractValidNumbers_handlesEmptyOrInvalidJson() {
        assertEquals(Collections.emptyList(), EmergencyMessageFormatter.extractValidNumbers(null));
        assertEquals(Collections.emptyList(), EmergencyMessageFormatter.extractValidNumbers(""));
        assertEquals(Collections.emptyList(), EmergencyMessageFormatter.extractValidNumbers("{invalid}"));
        assertEquals(Collections.emptyList(), EmergencyMessageFormatter.extractValidNumbers("[]"));
    }

    @Test
    public void hasValidCoordinates_rejectsZeroAndNonFinite() {
        assertFalse(EmergencyMessageFormatter.hasValidCoordinates(0.0, 0.0));
        assertFalse(EmergencyMessageFormatter.hasValidCoordinates(Double.NaN, 73.8567));
        assertFalse(EmergencyMessageFormatter.hasValidCoordinates(18.5204, Double.POSITIVE_INFINITY));
        assertTrue(EmergencyMessageFormatter.hasValidCoordinates(18.5204, 73.8567));
    }

    @Test
    public void buildEmergencyMessage_formatsLocaleIndependentMapsLinkAndEvidence() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            String msg = EmergencyMessageFormatter.buildEmergencyMessage(
                    "EMERGENCY SOS ALERT!",
                    "Manual SOS with Audio",
                    "help",
                    18.52043,
                    73.85674,
                    true,
                    "https://res.cloudinary.com/demo/audio.m4a"
            );
            assertTrue(msg.contains("https://maps.google.com/?q=18.520430,73.856740"));
            assertTrue(msg.contains("Reason: Manual SOS with Audio"));
            assertTrue(msg.contains("Details: help"));
            assertTrue(msg.contains("Audio Evidence: https://res.cloudinary.com/demo/audio.m4a"));
            // Keep pure ASCII so SMS stays in GSM-7 160-character segments.
            for (int i = 0; i < msg.length(); i++) {
                assertTrue("Non-ASCII char at index " + i, msg.charAt(i) <= 127);
            }
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    public void buildEmergencyMessage_handlesMissingLocationGracefully() {
        String msg = EmergencyMessageFormatter.buildEmergencyMessage(
                "OFFLINE EMERGENCY ALERT!",
                "Offline SOS Triggered",
                null,
                0.0,
                0.0,
                false,
                null
        );
        assertTrue(msg.contains("Location: Unavailable (GPS off or no fix)"));
        assertFalse(msg.contains("maps.google.com"));
    }
}
