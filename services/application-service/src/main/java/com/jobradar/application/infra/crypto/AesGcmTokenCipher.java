package com.jobradar.application.infra.crypto;

import com.jobradar.application.application.port.TokenCipher;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM for OAuth secrets at rest. The key is SHA-256 of {@code JOBRADAR_TOKEN_ENCRYPTION_SECRET}
 * (a long random string from the environment, never stored next to the data). Each value gets a fresh
 * 96-bit nonce, and the owner's user id is the additional authenticated data, so a ciphertext moved to
 * another user's row fails authentication instead of decrypting.
 *
 * <p>Format: {@code v1:} + base64(nonce ‖ ciphertext ‖ tag). The prefix leaves room for key rotation.
 */
public final class AesGcmTokenCipher implements TokenCipher {

    static final String PREFIX = "v1:";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    /** Shorter secrets are refused: the key is only as strong as the secret it is derived from. */
    static final int MIN_SECRET_LENGTH = 32;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    /** @param secret null or blank leaves the cipher unconfigured (Gmail linking is then unavailable) */
    public AesGcmTokenCipher(String secret) {
        if (secret == null || secret.isBlank()) {
            this.key = null;
            return;
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalArgumentException("JOBRADAR_TOKEN_ENCRYPTION_SECRET must be at least "
                    + MIN_SECRET_LENGTH + " characters");
        }
        this.key = new SecretKeySpec(sha256(secret), "AES");
    }

    @Override
    public boolean configured() {
        return key != null;
    }

    @Override
    public String encrypt(String plaintext, UUID owner) {
        requireKey();
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, nonce, owner);
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(Math.addExact(nonce.length, sealed.length)).put(nonce).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    @Override
    public String decrypt(String ciphertext, UUID owner) {
        requireKey();
        if (ciphertext == null || !ciphertext.startsWith(PREFIX)) {
            throw new IllegalStateException("not a v1 token ciphertext");
        }
        byte[] data;
        try {
            data = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("token ciphertext is not base64", e);
        }
        if (data.length <= NONCE_BYTES) {
            throw new IllegalStateException("token ciphertext is truncated");
        }
        ByteBuffer buffer = ByteBuffer.wrap(data);
        byte[] nonce = new byte[NONCE_BYTES];
        buffer.get(nonce);
        byte[] sealed = new byte[buffer.remaining()];
        buffer.get(sealed);
        try {
            return new String(cipher(Cipher.DECRYPT_MODE, nonce, owner).doFinal(sealed), StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new IllegalStateException("token ciphertext failed authentication (tampered, other owner or key)");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM decryption failed", e);
        }
    }

    private Cipher cipher(int mode, byte[] nonce, UUID owner) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(owner.toString().getBytes(StandardCharsets.US_ASCII));
        return cipher;
    }

    private void requireKey() {
        if (key == null) {
            throw new IllegalStateException("token encryption is not configured");
        }
    }

    private static byte[] sha256(String secret) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
