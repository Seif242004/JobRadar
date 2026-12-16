package com.jobradar.identity.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Password rules, following NIST SP 800-63B rather than composition rules: length matters, forced
 * symbol/digit mixes do not. A minimum of 10 characters, at most 72 bytes because BCrypt ignores
 * (and Spring Security rejects) anything longer, not a single repeated character, and not the
 * account's own email address.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    /** BCrypt only hashes the first 72 bytes of its input. */
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {}

    /** Returns every rule the password breaks; empty means acceptable. */
    public static List<String> violations(String password, String email) {
        List<String> violations = new ArrayList<>();
        if (password == null || password.isEmpty()) {
            violations.add("password is required");
            return violations;
        }
        if (password.codePointCount(0, password.length()) < MIN_LENGTH) {
            violations.add("must be at least " + MIN_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            violations.add("must be at most " + MAX_BYTES + " bytes");
        }
        if (password.isBlank()) {
            violations.add("must not be only whitespace");
        } else if (password.codePoints().distinct().count() == 1) {
            violations.add("must not repeat a single character");
        }
        if (email != null && password.trim().toLowerCase(Locale.ROOT).equals(email.trim().toLowerCase(Locale.ROOT))) {
            violations.add("must not be your email address");
        }
        return violations;
    }

    /** Throws {@link WeakPasswordException} when the password breaks any rule. */
    public static void check(String password, String email) {
        List<String> violations = violations(password, email);
        if (!violations.isEmpty()) {
            throw new WeakPasswordException(violations);
        }
    }
}
