package com.example.woshield;

import java.util.regex.Pattern;

/**
 * Validates emergency contact inputs so contacts can only be saved with a name
 * and a 10-digit mobile number (never an email address or arbitrary text).
 */
public final class EmergencyContactValidator {

    public static final String ERROR_EMPTY_NAME = "Please enter a valid name";
    public static final String ERROR_EMAIL_IN_NAME = "Enter name only, not an email address";
    public static final String ERROR_EMPTY_NUMBER = "Please enter a mobile number";
    public static final String ERROR_INVALID_NUMBER = "Enter a valid 10-digit mobile number";

    private static final Pattern MOBILE_NUMBER_PATTERN = Pattern.compile("[0-9]{10}");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private EmergencyContactValidator() {
    }

    /**
     * Validates a contact name and rejects blank values or email addresses.
     *
     * @return an error message when invalid, or {@code null} when valid.
     */
    public static String validateName(String name) {
        if (name == null) {
            return ERROR_EMPTY_NAME;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return ERROR_EMPTY_NAME;
        }
        if (trimmed.contains("@") || EMAIL_PATTERN.matcher(trimmed).matches()) {
            return ERROR_EMAIL_IN_NAME;
        }
        return null;
    }

    /**
     * Validates that a mobile number contains exactly 10 ASCII digits (0-9).
     *
     * @return an error message when invalid, or {@code null} when valid.
     */
    public static String validateMobileNumber(String mobileNumber) {
        if (mobileNumber == null) {
            return ERROR_EMPTY_NUMBER;
        }
        String trimmed = mobileNumber.trim();
        if (trimmed.isEmpty()) {
            return ERROR_EMPTY_NUMBER;
        }
        if (!MOBILE_NUMBER_PATTERN.matcher(trimmed).matches()) {
            return ERROR_INVALID_NUMBER;
        }
        return null;
    }

    /**
     * Returns {@code true} only when both the contact name and 10-digit mobile number are valid.
     */
    public static boolean isValidContact(String name, String mobileNumber) {
        return validateName(name) == null && validateMobileNumber(mobileNumber) == null;
    }
}
