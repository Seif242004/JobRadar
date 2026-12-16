package com.jobradar.notification.infra.channel.webpush;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.function.Supplier;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * RFC 8291 message encryption for Web Push with the RFC 8188 {@code aes128gcm} content coding. The push
 * service only relays ciphertext; only the browser that holds the subscription's private key and auth
 * secret can read it.
 *
 * <pre>
 * ecdh   = ECDH(as_private, ua_public)                               (as = fresh key per message)
 * ikm    = HKDF(salt=auth_secret, ikm=ecdh, info="WebPush: info\0" || ua_public || as_public, 32)
 * cek    = HKDF(salt, ikm, "Content-Encoding: aes128gcm\0", 16)
 * nonce  = HKDF(salt, ikm, "Content-Encoding: nonce\0", 12)
 * body   = salt(16) || rs(4) || idlen(1)=65 || as_public(65) || AES-GCM(cek, nonce, plaintext || 0x02)
 * </pre>
 */
public final class Aes128Gcm {

    /** One record holds the whole message; push services accept at most 4096 bytes of payload. */
    static final int RECORD_SIZE = 4096;
    static final int MAX_PLAINTEXT = RECORD_SIZE - 16 - 1 - 86;
    private static final byte LAST_RECORD = 0x02;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Supplier<KeyPair> ephemeralKeys;

    public Aes128Gcm() {
        this(P256::generate);
    }

    Aes128Gcm(Supplier<KeyPair> ephemeralKeys) {
        this.ephemeralKeys = ephemeralKeys;
    }

    public byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret) {
        if (plaintext.length > MAX_PLAINTEXT) {
            throw new IllegalArgumentException("a Web Push payload is at most " + MAX_PLAINTEXT + " bytes");
        }
        KeyPair as = ephemeralKeys.get();
        byte[] asPublic = P256.encode((ECPublicKey) as.getPublic());
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] ecdh = ecdh((ECPrivateKey) as.getPrivate(), P256.publicKey(uaPublic));
        Keys keys = deriveKeys(ecdh, authSecret, uaPublic, asPublic, salt);

        byte[] record = Arrays.copyOf(plaintext, plaintext.length + 1);
        record[plaintext.length] = LAST_RECORD;
        byte[] ciphertext = gcm(Cipher.ENCRYPT_MODE, keys, record);

        return ByteBuffer.allocate(16 + 4 + 1 + asPublic.length + ciphertext.length)
                .put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(ciphertext)
                .array();
    }

    /** The browser's side; used by tests to prove a payload round-trips. */
    public static byte[] decrypt(byte[] body, ECPrivateKey uaPrivate, byte[] uaPublic, byte[] authSecret) {
        ByteBuffer in = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        in.get(salt);
        in.getInt();
        byte[] asPublic = new byte[in.get() & 0xff];
        in.get(asPublic);
        byte[] ciphertext = new byte[in.remaining()];
        in.get(ciphertext);
        byte[] ecdh = ecdh(uaPrivate, P256.publicKey(asPublic));
        byte[] record = gcm(Cipher.DECRYPT_MODE, deriveKeys(ecdh, authSecret, uaPublic, asPublic, salt), ciphertext);
        int end = record.length - 1;
        while (end >= 0 && record[end] == 0) {
            end--;
        }
        if (end < 0 || record[end] != LAST_RECORD) {
            throw new IllegalArgumentException("missing the last-record delimiter");
        }
        return Arrays.copyOf(record, end);
    }

    private record Keys(byte[] cek, byte[] nonce) {}

    private static Keys deriveKeys(byte[] ecdh, byte[] authSecret, byte[] uaPublic, byte[] asPublic, byte[] salt) {
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic);
        byte[] ikm = hkdf(authSecret, ecdh, keyInfo, 32);
        byte[] cek = hkdf(salt, ikm, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = hkdf(salt, ikm, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);
        return new Keys(cek, nonce);
    }

    private static byte[] gcm(int mode, Keys keys, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(keys.cek(), "AES"), new GCMParameterSpec(128, keys.nonce()));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-128-GCM failed", e);
        }
    }

    private static byte[] ecdh(ECPrivateKey privateKey, ECPublicKey publicKey) {
        try {
            KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
            agreement.init(privateKey);
            agreement.doPhase(publicKey, true);
            return agreement.generateSecret();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("ECDH failed", e);
        }
    }

    /** RFC 5869 HKDF-SHA-256 for outputs of at most one block (32 bytes), which is all Web Push needs. */
    static byte[] hkdf(byte[] salt, byte[] ikm, byte[] info, int length) {
        byte[] prk = hmac(salt, ikm);
        return Arrays.copyOf(hmac(prk, concat(info, new byte[] {1})), length);
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 failed", e);
        }
    }

    private static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        ByteBuffer out = ByteBuffer.allocate(length);
        for (byte[] part : parts) {
            out.put(part);
        }
        return out.array();
    }
}
