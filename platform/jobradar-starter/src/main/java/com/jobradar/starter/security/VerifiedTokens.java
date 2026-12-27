package com.jobradar.starter.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Access tokens whose signature was checked a moment ago. A browser sends the same token with every
 * request for 15 minutes, and checking its signature again in the gateway and in the service was
 * more than half of the CPU time of a small request on the free deploy.
 *
 * <p>Only the signature check is remembered. Expiry and issuer are checked every time, and an entry lasts
 * {@link #KEEP}, so a signing key that is withdrawn stops working within that time. The key is the whole
 * token, signature included, so a changed token is never found here.
 *
 * <p>In JobRadar lite the gateway and all services run in one JVM and trust the same published keys, so they
 * share what was checked ({@link #trusting}): opening the app checks a token once instead of once per service.
 */
public final class VerifiedTokens {

    static final Duration KEEP = Duration.ofMinutes(5);
    static final int MAX_TOKENS = 2_000;

    /** Checked tokens per source of keys: a token is only known to those who trust the keys that checked it. */
    private static final Map<Object, Map<String, Entry>> SHARED = new ConcurrentHashMap<>();

    /**
     * What identity-service signs with: ES256 now, RS256 until the last key from before the switch is replaced.
     * Decoders must name both, since their default is RS256 alone.
     */
    public static final Set<SignatureAlgorithm> ALGORITHMS =
            Set.of(SignatureAlgorithm.ES256, SignatureAlgorithm.RS256);

    private record Entry(Jwt jwt, Instant until) {}

    private final OAuth2TokenValidator<Jwt> validator;
    private final Clock clock;
    private final Map<String, Entry> tokens;

    /** @param validator the decoder's own checks on the claims: expiry, issuer */
    public VerifiedTokens(OAuth2TokenValidator<Jwt> validator, Clock clock) {
        this(newest(), validator, clock);
    }

    private VerifiedTokens(Map<String, Entry> tokens, OAuth2TokenValidator<Jwt> validator, Clock clock) {
        this.tokens = tokens;
        this.validator = validator;
        this.clock = clock;
    }

    /** Shared, within this JVM, by everyone who checks signatures against the same {@code keys}. */
    public static VerifiedTokens trusting(Object keys, OAuth2TokenValidator<Jwt> validator, Clock clock) {
        return new VerifiedTokens(SHARED.computeIfAbsent(keys, k -> newest()), validator, clock);
    }

    private static Map<String, Entry> newest() {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                return size() > MAX_TOKENS;
            }
        };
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
    public JwtDecoder before(JwtDecoder decoder) {
        return token -> find(token).orElseGet(() -> {
            Jwt jwt = decoder.decode(token);
            remember(token, jwt);
            return jwt;
        });
    }
}
