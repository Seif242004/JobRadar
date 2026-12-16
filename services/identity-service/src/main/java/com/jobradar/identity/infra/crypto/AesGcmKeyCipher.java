package com.jobradar.identity.infra.crypto;

import com.jobradar.identity.application.port.KeyCipher;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AES-256-GCM encryption of signing-key private halves. GCM authenticates as well as encrypts, so a
 * wrong secret or a modified row fails loudly instead of yielding garbage; the key id is bound in as
 * associated data. Stored format: Base64 of {@code iv (12 bytes) || ciphertext || tag (16 bytes)},
 * with a fresh random IV per encryption.
 *
 * <p>The AES key is derived from {@code JOBRADAR_KEY_ENCRYPTION_SECRET} with PBKDF2-HMAC-SHA256, so
 * an operator can use a passphrase as well as random bytes. Without a secret an ephemeral AES key is
 * generated at boot: fine on a laptop, but each restart then makes the stored private key unreadable
 * and a new signing key is generated (tokens signed before the restart stay valid until they expire,
 * because the retired public key is still published).
 */
public class AesGcmKeyCipher implements KeyCipher {

    private static final Logger log = LoggerFactory.getLogger(AesGcmKeyCipher.class);

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BITS = 256;
    /** OWASP 2023 recommendation for PBKDF2-HMAC-SHA256; runs once per boot. */
    private static final int PBKDF2_ITERATIONS = 600_000;
    /** Fixed, public salt: the secret is per deployment, so the salt only separates this use from others. */
    private static final byte[] SALT = "jobradar/identity/signing-key-encryption/v1".getBytes(StandardCharsets.UTF_8);

    private final SecretKey key;
    private final boolean persistent;
    private final SecureRandom random = new SecureRandom();

    private AesGcmKeyCipher(SecretKey key, boolean persistent) {
        this.key = key;
        this.persistent = persistent;
    }

    /** Derives the key from the configured secret, or generates an ephemeral one (with a warning) if blank. */
    public static AesGcmKeyCipher fromSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            log.warn("JOBRADAR_KEY_ENCRYPTION_SECRET is not set: using an ephemeral key-encryption key for this boot "
                    + "only. A new JWT signing key will be generated on every restart. Set the variable (32+ random "
                    + "characters) for any shared or production deployment.");
            return new AesGcmKeyCipher(randomKey(), false);
        }
        return new AesGcmKeyCipher(derive(secret), true);
    }

    @Override
    public String encrypt(byte[] plaintext, String associatedData) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(plaintext);
            return Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(Math.addExact(iv.length, ciphertext.length)).put(iv).put(ciphertext).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    @Override
    public byte[] decrypt(String encoded, String associatedData) {
        try {
            byte[] blob = Base64.getDecoder().decode(encoded);
            if (blob.length <= IV_BYTES) {
                throw new KeyDecryptionException("ciphertext is too short", null);
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new KeyDecryptionException("cannot decrypt the private key of " + associatedData
                    + " (different encryption secret, or tampered data)", e);
        }
    }

    @Override
    public boolean persistent() {
        return persistent;
    }

    private static SecretKey derive(String secret) {
        try {
            PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), SALT, PBKDF2_ITERATIONS, KEY_BITS);
            byte[] bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return new SecretKeySpec(bytes, "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("cannot derive the key-encryption key", e);
        }
    }

    private static SecretKey randomKey() {
        try {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(KEY_BITS);
            return generator.generateKey();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("cannot generate an AES key", e);
        }
    }
}
