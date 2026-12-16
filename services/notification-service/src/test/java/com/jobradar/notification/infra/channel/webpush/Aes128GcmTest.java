package com.jobradar.notification.infra.channel.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class Aes128GcmTest {

    /** RFC 8291 Appendix A. */
    static final String RFC_UA_PRIVATE = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    static final String RFC_UA_PUBLIC =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    static final String RFC_AUTH = "BTBZMqHH6r4Tts7J_aSIgg";
    static final String RFC_BODY = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vC"
            + "YLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN";

    @Test
    void decryptsTheRfc8291Example() {
        byte[] plaintext = Aes128Gcm.decrypt(P256.base64url(RFC_BODY), P256.privateKey(P256.base64url(RFC_UA_PRIVATE)),
                P256.base64url(RFC_UA_PUBLIC), P256.base64url(RFC_AUTH));

        assertThat(new String(plaintext, StandardCharsets.UTF_8)).isEqualTo("When I grow up, I want to be a watermelon");
    }

    @Test
    void whatItEncryptsTheBrowserCanDecrypt() {
        KeyPair browser = P256.generate();
        byte[] uaPublic = P256.encode((ECPublicKey) browser.getPublic());
        byte[] auth = new byte[16];
        Arrays.fill(auth, (byte) 7);
        byte[] message = "{\"title\":\"Apply now\"}".getBytes(StandardCharsets.UTF_8);

        byte[] body = new Aes128Gcm().encrypt(message, uaPublic, auth);

        // salt(16) + rs(4) + idlen(1) + key(65) + ciphertext(len + 1 delimiter + 16 tag)
        assertThat(body).hasSize(86 + message.length + 17);
        assertThat(Arrays.copyOfRange(body, 16, 20)).containsExactly(0, 0, 0x10, 0);
        assertThat(Aes128Gcm.decrypt(body, (ECPrivateKey) browser.getPrivate(), uaPublic, auth)).isEqualTo(message);
    }

    @Test
    void eachMessageUsesAFreshKey() {
        KeyPair browser = P256.generate();
        byte[] uaPublic = P256.encode((ECPublicKey) browser.getPublic());
        byte[] auth = new byte[16];
        Aes128Gcm aes = new Aes128Gcm();

        byte[] first = aes.encrypt(new byte[] {1}, uaPublic, auth);
        byte[] second = aes.encrypt(new byte[] {1}, uaPublic, auth);

        assertThat(Arrays.copyOfRange(first, 21, 86)).isNotEqualTo(Arrays.copyOfRange(second, 21, 86));
    }

    @Test
    void refusesAKeyThatIsNotOnTheCurve() {
        byte[] bogus = new byte[65];
        bogus[0] = 0x04;
        bogus[1] = 1;

        assertThatThrownBy(() -> new Aes128Gcm().encrypt(new byte[] {1}, bogus, new byte[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAnOversizedPayload() {
        KeyPair browser = P256.generate();
        assertThatThrownBy(() -> new Aes128Gcm().encrypt(new byte[Aes128Gcm.MAX_PLAINTEXT + 1],
                P256.encode((ECPublicKey) browser.getPublic()), new byte[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
