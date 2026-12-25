package com.jobradar.starter.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Access tokens whose signature was checked a moment ago. A browser sends the same token with every
 * request for 15 minutes, and checking its RSA signature again in the gateway and in the service was
 * more than half of the CPU time of a small request on the free deploy.
 *
 * <p>Only the signature check is remembered. Expiry and issuer are checked every time, and an entry lasts
 * {@link #KEEP}, so a signing key that is withdrawn stops working within that time. The key is the whole
 * token, signature included, so a changed token is never found here.
 */
public final class VerifiedTokens {

    static final Duration KEEP = Duration.ofMinutes(5);
    static final int MAX_TOKENS = 1_000;

    private record Entry(Jwt jwt, Instant until) {}

    private final OAuth2TokenValidator<Jwt> validator;
    private final Clock clock;
    private final Map<String, Entry> tokens = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > MAX_TOKENS;
        }
    };

    /** @param validator the decoder's own checks on the claims: expiry, issuer */
    public VerifiedTokens(OAuth2TokenValidator<Jwt> validator, Clock clock) {
        this.validator = validator;
        this.clock = clock;
    }

    /** The token's claims, if its signature was checked recently and it is still valid now. */
    public Optional<Jwt> find(String token) {
        Entry entry;
        synchronized (tokens) {
            entry = tokens.get(token);
            if (entry != null && !clock.instant().isBefore(entry.until())) {
                tokens.remove(token);
                entry = null;
            }
        }
        return Optional.ofNullable(entry).map(Entry::jwt).filter(jwt -> !validator.validate(jwt).hasErrors());
    }

    public void remember(String token, Jwt jwt) {
        synchronized (tokens) {
            tokens.put(token, new Entry(jwt, clock.instant().plus(KEEP)));
        }
    }

    /** A decoder that asks {@code decoder} only for tokens not checked recently; it also words the refusals. */
    public static JwtDecoder in(JwtDecoder decoder, OAuth2TokenValidator<Jwt> validator, Clock clock) {
        VerifiedTokens verified = new VerifiedTokens(validator, clock);
        return token -> verified.find(token).orElseGet(() -> {
            Jwt jwt = decoder.decode(token);
            verified.remember(token, jwt);
            return jwt;
        });
    }
}
