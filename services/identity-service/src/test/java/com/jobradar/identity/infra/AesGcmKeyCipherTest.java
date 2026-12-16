package com.jobradar.identity.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.identity.application.port.KeyCipher;
import com.jobradar.identity.infra.crypto.AesGcmKeyCipher;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class AesGcmKeyCipherTest {

    private static final byte[] SECRET_KEY_BYTES = "private key bytes".getBytes(StandardCharsets.UTF_8);

    @Test
    void roundTripsWithTheSameSecretAcrossInstances() {
        // Two instances from one secret stand for two boots or two replicas.
        AesGcmKeyCipher first = AesGcmKeyCipher.fromSecret("a deployment secret of decent length");
        AesGcmKeyCipher second = AesGcmKeyCipher.fromSecret("a deployment secret of decent length");
        String encrypted = first.encrypt(SECRET_KEY_BYTES, "kid-1");
        assertThat(second.decrypt(encrypted, "kid-1")).isEqualTo(SECRET_KEY_BYTES);
        assertThat(first.persistent()).isTrue();
    }

    @Test
    void usesAFreshIvForEveryEncryption() {
        AesGcmKeyCipher cipher = AesGcmKeyCipher.fromSecret(null);
        assertThat(cipher.encrypt(SECRET_KEY_BYTES, "kid")).isNotEqualTo(cipher.encrypt(SECRET_KEY_BYTES, "kid"));
    }

    @Test
    void aCiphertextMovedToAnotherKidDoesNotDecrypt() {
        AesGcmKeyCipher cipher = AesGcmKeyCipher.fromSecret(null);
        String encrypted = cipher.encrypt(SECRET_KEY_BYTES, "kid-1");
        assertThatThrownBy(() -> cipher.decrypt(encrypted, "kid-2")).isInstanceOf(KeyCipher.KeyDecryptionException.class);
    }

    @Test
    void tamperingIsDetected() {
        AesGcmKeyCipher cipher = AesGcmKeyCipher.fromSecret(null);
        byte[] blob = Base64.getDecoder().decode(cipher.encrypt(SECRET_KEY_BYTES, "kid"));
        blob[blob.length - 1] ^= 1;
        String tampered = Base64.getEncoder().encodeToString(blob);
        assertThatThrownBy(() -> cipher.decrypt(tampered, "kid")).isInstanceOf(KeyCipher.KeyDecryptionException.class);
        assertThatThrownBy(() -> cipher.decrypt("AAAA", "kid")).isInstanceOf(KeyCipher.KeyDecryptionException.class);
    }

    @Test
    void withoutASecretEachBootHasItsOwnKey() {
        AesGcmKeyCipher boot1 = AesGcmKeyCipher.fromSecret("");
        AesGcmKeyCipher boot2 = AesGcmKeyCipher.fromSecret("");
        assertThat(boot1.persistent()).isFalse();
        String encrypted = boot1.encrypt(SECRET_KEY_BYTES, "kid");
        assertThatThrownBy(() -> boot2.decrypt(encrypted, "kid")).isInstanceOf(KeyCipher.KeyDecryptionException.class);
    }
}
