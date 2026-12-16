package com.jobradar.identity.application.port;

/**
 * Encrypts signing-key private halves at rest. The associated data (the key id) is authenticated but
 * not encrypted, so a ciphertext copied onto another row fails to decrypt.
 */
public interface KeyCipher {

    String encrypt(byte[] plaintext, String associatedData);

    /** @throws KeyDecryptionException when the ciphertext was made with another secret or was tampered with */
    byte[] decrypt(String ciphertext, String associatedData);

    /** True when the encryption key is derived from a configured secret rather than generated per boot. */
    boolean persistent();

    /** Thrown when a stored private key cannot be decrypted with the current secret. */
    class KeyDecryptionException extends RuntimeException {
        public KeyDecryptionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
