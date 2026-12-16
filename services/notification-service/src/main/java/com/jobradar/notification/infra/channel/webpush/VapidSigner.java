package com.jobradar.notification.infra.channel.webpush;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;

/**
 * RFC 8292 VAPID: the application server proves its identity to a push service with a short-lived ES256
 * JWT whose audience is the push service's origin, plus its public key. The push service accepts only
 * subscriptions created with that same public key, so a stolen endpoint is useless to anyone else.
 */
public final class VapidSigner {

    /** RFC 8292 caps a token at 24 hours; a shorter life keeps a leaked header worthless sooner. */
    static final Duration TOKEN_LIFETIME = Duration.ofHours(12);
    private static final String HEADER = P256.base64url("{\"typ\":\"JWT\",\"alg\":\"ES256\"}"
            .getBytes(StandardCharsets.UTF_8));

    private final ECPrivateKey privateKey;
    private final String publicKey;
    private final String subject;
    private final Clock clock;

    /**
     * @param publicKey  base64url uncompressed point, as given to browsers for {@code applicationServerKey}
     * @param privateKey base64url 32-byte scalar
     * @param subject    a {@code mailto:} or {@code https:} contact for the push service operator
     */
    public VapidSigner(String publicKey, String privateKey, String subject, Clock clock) {
        // Parsing both validates the configuration at start-up instead of at the first push.
        P256.publicKey(P256.base64url(publicKey));
        this.privateKey = P256.privateKey(P256.base64url(privateKey));
        this.publicKey = publicKey.strip();
        this.subject = subject;
        this.clock = clock;
    }

    /** The {@code Authorization} header value for a request to {@code endpoint}. */
    public String authorization(URI endpoint) {
        return "vapid t=" + token(endpoint) + ", k=" + publicKey;
    }

    String token(URI endpoint) {
        String audience = endpoint.getScheme() + "://" + endpoint.getRawAuthority();
        long exp = clock.instant().plus(TOKEN_LIFETIME).getEpochSecond();
        String claims = "{\"aud\":\"" + audience + "\",\"exp\":" + exp + ",\"sub\":\"" + subject + "\"}";
        String signingInput = HEADER + "." + P256.base64url(claims.getBytes(StandardCharsets.UTF_8));
        try {
            // P1363 format gives the raw 64-byte r||s that JWS ES256 wants, not ASN.1 DER.
            Signature es256 = Signature.getInstance("SHA256withECDSAinP1363Format");
            es256.initSign(privateKey);
            es256.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + P256.base64url(es256.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("ES256 signing failed", e);
        }
    }

    public String publicKey() {
        return publicKey;
    }
}
