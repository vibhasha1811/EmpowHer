package com.example.woshield;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class StaticLoginHelperTest {

    @Test
    public void authenticate_returnsAdminForStaticAdminCredentials() {
        assertEquals(StaticLoginHelper.ROLE_ADMIN,
                StaticLoginHelper.authenticate("admin@woshield.com", "admin123"));
        assertEquals(StaticLoginHelper.ROLE_ADMIN,
                StaticLoginHelper.authenticate("  Admin@woshield.com ", "admin123"));
    }

    @Test
    public void authenticate_returnsUserForStaticUserCredentials() {
        assertEquals(StaticLoginHelper.ROLE_USER,
                StaticLoginHelper.authenticate("user@woshield.com", "user123"));
        assertEquals(StaticLoginHelper.ROLE_USER,
                StaticLoginHelper.authenticate("  User@woshield.com ", "user123"));
    }

    @Test
    public void authenticate_returnsNullForInvalidOrMissingCredentials() {
        assertNull(StaticLoginHelper.authenticate(null, "user123"));
        assertNull(StaticLoginHelper.authenticate("user@woshield.com", null));
        assertNull(StaticLoginHelper.authenticate("user@woshield.com", "wrong"));
        assertNull(StaticLoginHelper.authenticate("admin@woshield.com", "ADMIN123"));
        assertNull(StaticLoginHelper.authenticate("other@example.com", "user123"));
    }
}
