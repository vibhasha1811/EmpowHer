package com.example.woshield;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EmergencyContactValidatorTest {

    @Test
    public void validateName_acceptsNormalNames() {
        assertNull(EmergencyContactValidator.validateName("Mom"));
        assertNull(EmergencyContactValidator.validateName("  Priya Sharma  "));
        assertNull(EmergencyContactValidator.validateName("Sister-1"));
    }

    @Test
    public void validateName_rejectsBlankOrNull() {
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NAME, EmergencyContactValidator.validateName(null));
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NAME, EmergencyContactValidator.validateName(""));
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NAME, EmergencyContactValidator.validateName("   "));
    }

    @Test
    public void validateName_rejectsEmailAddresses() {
        assertEquals(EmergencyContactValidator.ERROR_EMAIL_IN_NAME,
                EmergencyContactValidator.validateName("mom@example.com"));
        assertEquals(EmergencyContactValidator.ERROR_EMAIL_IN_NAME,
                EmergencyContactValidator.validateName("user@domain"));
    }

    @Test
    public void validateMobileNumber_acceptsExactlyTenDigits() {
        assertNull(EmergencyContactValidator.validateMobileNumber("9876543210"));
        assertNull(EmergencyContactValidator.validateMobileNumber("  0123456789  "));
    }

    @Test
    public void validateMobileNumber_rejectsBlankOrNull() {
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NUMBER,
                EmergencyContactValidator.validateMobileNumber(null));
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NUMBER,
                EmergencyContactValidator.validateMobileNumber(""));
        assertEquals(EmergencyContactValidator.ERROR_EMPTY_NUMBER,
                EmergencyContactValidator.validateMobileNumber("   "));
    }

    @Test
    public void validateMobileNumber_rejectsTooShortTooLongEmailsAndSymbols() {
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("987654321"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("98765432101"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("+919876543210"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("98765-43210"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("98765 43210"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("mom@example.com"));
        assertEquals(EmergencyContactValidator.ERROR_INVALID_NUMBER,
                EmergencyContactValidator.validateMobileNumber("98765abcde"));
    }

    @Test
    public void isValidContact_requiresBothValidNameAndTenDigitNumber() {
        assertTrue(EmergencyContactValidator.isValidContact("Mom", "9876543210"));
        assertFalse(EmergencyContactValidator.isValidContact("mom@example.com", "9876543210"));
        assertFalse(EmergencyContactValidator.isValidContact("Mom", "mom@example.com"));
        assertFalse(EmergencyContactValidator.isValidContact("Mom", "98765432101"));
        assertFalse(EmergencyContactValidator.isValidContact("", "9876543210"));
    }
}
