package com.example.woshield;

/**
 * Resolves built-in static login credentials for quick offline or demo access.
 */
public final class StaticLoginHelper {

    public static final String ADMIN_EMAIL = "admin@woshield.com";
    public static final String ADMIN_PASSWORD = "admin123";
    public static final String USER_EMAIL = "user@woshield.com";
    public static final String USER_PASSWORD = "user123";

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    private StaticLoginHelper() {
    }

    /**
     * Returns {@link #ROLE_ADMIN}, {@link #ROLE_USER}, or {@code null} when the given
     * credentials do not match a static account.
     */
    public static String authenticate(String email, String password) {
        if (email == null || password == null) {
            return null;
        }
        String normalizedEmail = email.trim();
        if (ADMIN_EMAIL.equalsIgnoreCase(normalizedEmail) && ADMIN_PASSWORD.equals(password)) {
            return ROLE_ADMIN;
        }
        if (USER_EMAIL.equalsIgnoreCase(normalizedEmail) && USER_PASSWORD.equals(password)) {
            return ROLE_USER;
        }
        return null;
    }
}
