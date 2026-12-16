package com.jobradar.application.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Proof Key for Code Exchange (RFC 7636) and the OAuth {@code state}. The verifier stays here; only its
 * S256 challenge goes to Google, so a stolen authorization code is useless without this service.
 */
public final class Pkce {

    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();

    private Pkce() {}

    /** 32 random bytes as base64url: 43 characters, the RFC's minimum length and well above its entropy floor. */
    public static String newVerifier(SecureRandom random) {
        return randomToken(random, 32);
    }

    /** An unguessable, single-use {@code state} value. */
    public static String newState(SecureRandom random) {
        return randomToken(random, 32);
    }

    /** {@code BASE64URL(SHA-256(ASCII(verifier)))}, the S256 method. */
    public static String challenge(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return URL.encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every JDK", e);
        }
    }

    private static String randomToken(SecureRandom random, int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return URL.encodeToString(value);
    }
}
