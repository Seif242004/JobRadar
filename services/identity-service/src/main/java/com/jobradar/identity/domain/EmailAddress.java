package com.jobradar.identity.domain;

import java.util.Locale;

/**
 * Email addresses are compared case-insensitively. We store them trimmed and lower-cased (the table
 * enforces it with a check constraint), so a unique index on the plain column is enough and
 * {@code Seif@x.com} cannot register twice as {@code seif@x.com}.
 */
public final class EmailAddress {

    private EmailAddress() {}

    public static String normalize(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email is required");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** {@code s***@example.com}: enough to correlate log lines without logging the full address. */
    public static String mask(String email) {
        if (email == null) {
            return "null";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
