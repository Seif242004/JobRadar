package com.jobradar.contracts;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * RFC 9562 version 7 UUIDs: 48 bits of Unix milliseconds followed by random bits.
 *
 * <p>Time-ordered IDs keep B-tree inserts at the right edge of the index (unlike random v4 IDs) and
 * sort events and rows by creation time for free.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {}

    public static UUID next() {
        return next(Clock.systemUTC());
    }

    public static UUID next(Clock clock) {
        long millis = clock.millis();
        long randA = RANDOM.nextInt(1 << 12);
        // Most significant 64 bits: 48-bit timestamp | 4-bit version (0111) | 12 random bits.
        long msb = (millis << 16) | (0x7L << 12) | randA;
        // Least significant 64 bits: 2-bit variant (10) | 62 random bits.
        long lsb = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }

    /** Milliseconds since the epoch encoded in a v7 UUID. */
    public static long timestampOf(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("not a version 7 UUID: " + uuid);
        }
        return uuid.getMostSignificantBits() >>> 16;
    }
}
