package com.jobradar.application.application.port;

import java.util.UUID;

/**
 * Authenticated encryption of OAuth secrets at rest. The owner's id is bound into each ciphertext, so a
 * token copied to another user's row does not decrypt.
 */
public interface TokenCipher {

    boolean configured();

    String encrypt(String plaintext, UUID owner);

    /** @throws IllegalStateException when the ciphertext was tampered with or bound to another owner */
    String decrypt(String ciphertext, UUID owner);
}
