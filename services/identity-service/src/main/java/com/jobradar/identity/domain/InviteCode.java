package com.jobradar.identity.domain;

import java.util.Locale;
import java.util.random.RandomGenerator;

/**
 * Invite codes are read aloud and typed by hand, so they use an alphabet without look-alikes
 * (no 0/O, 1/I/L) and are grouped as {@code ABCD-EFGH-JKMN-PQRS}. Sixteen symbols from a 31-symbol
 * alphabet give about 79 bits of entropy: unguessable, and still short. Input is normalized, so a user may
 * type lower case, spaces or no dashes.
 */
public final class InviteCode {

    /** 31 symbols: A-Z without I, L, O, and the digits 2-9. */
    static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final char[] SYMBOLS = ALPHABET.toCharArray();
    private static final int GROUPS = 4;
    private static final int GROUP_SIZE = 4;

    private InviteCode() {}

    /** A fresh code; pass a {@link java.security.SecureRandom} in production. */
    public static String generate(RandomGenerator random) {
        StringBuilder code = new StringBuilder(GROUPS * (GROUP_SIZE + 1));
        for (int g = 0; g < GROUPS; g++) {
            if (g > 0) {
                code.append('-');
            }
            for (int i = 0; i < GROUP_SIZE; i++) {
                code.append(SYMBOLS[random.nextInt(SYMBOLS.length)]);
            }
        }
        return code.toString();
    }

    /** Upper-cases and re-inserts dashes, so {@code "abcd efgh jkmn pqrs"} finds {@code ABCD-EFGH-JKMN-PQRS}. */
    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String compact = input.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (compact.length() != GROUPS * GROUP_SIZE) {
            return compact;
        }
        StringBuilder code = new StringBuilder();
        for (int g = 0; g < GROUPS; g++) {
            if (g > 0) {
                code.append('-');
            }
            code.append(compact, g * GROUP_SIZE, (g + 1) * GROUP_SIZE);
        }
        return code.toString();
    }
}
