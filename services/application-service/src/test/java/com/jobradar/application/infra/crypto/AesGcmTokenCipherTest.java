package com.jobradar.application.infra.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AesGcmTokenCipherTest {

    private static final String SECRET = "a-test-secret-that-is-long-enough-0123456789";
    private static final UUID OWNER = UUID.randomUUID();

    private final AesGcmTokenCipher cipher = new AesGcmTokenCipher(SECRET);

    @Test
    void roundTripsAndNeverRepeatsACiphertext() {
        String first = cipher.encrypt("1//refresh-token", OWNER);
        String second = cipher.encrypt("1//refresh-token", OWNER);

        assertThat(first).startsWith("v1:").doesNotContain("refresh").isNotEqualTo(second);
        assertThat(cipher.decrypt(first, OWNER)).isEqualTo("1//refresh-token");
        assertThat(cipher.decrypt(second, OWNER)).isEqualTo("1//refresh-token");
    }

    @Test
    void aTokenCopiedToAnotherUserDoesNotDecrypt() {
        String sealed = cipher.encrypt("token", OWNER);

        assertThatThrownBy(() -> cipher.decrypt(sealed, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("authentication");
    }

    @Test
    void tamperingOrAnotherKeyIsDetected() {
        String sealed = cipher.encrypt("token", OWNER);
        byte[] bytes = Base64.getDecoder().decode(sealed.substring(3));
        bytes[bytes.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);

        assertThatThrownBy(() -> cipher.decrypt(tampered, OWNER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AesGcmTokenCipher(SECRET + "x").decrypt(sealed, OWNER))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:AAAA", OWNER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("plain", OWNER)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutASecretItIsUnconfiguredAndAShortSecretIsRefused() {
        assertThat(new AesGcmTokenCipher(null).configured()).isFalse();
        assertThat(new AesGcmTokenCipher(" ").configured()).isFalse();
        assertThat(cipher.configured()).isTrue();
        assertThatThrownBy(() -> new AesGcmTokenCipher(null).encrypt("x", OWNER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AesGcmTokenCipher("short")).isInstanceOf(IllegalArgumentException.class);
    }
}
