package com.jobradar.starter.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

class VerifiedTokensTest {

    private static final class Time extends Clock {
        private Instant now = Instant.parse("2026-12-25T12:00:00Z");

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final Time time = new Time();
    private final AtomicInteger checks = new AtomicInteger();
    private final JwtDecoder decoder;

    VerifiedTokensTest() {
        JwtTimestampValidator expiry = new JwtTimestampValidator(Duration.ZERO);
        expiry.setClock(time);
        Instant expiresAt = time.now.plus(Duration.ofMinutes(3));
        JwtDecoder signature = token -> {
            checks.incrementAndGet();
            if (!token.startsWith("good") || !time.now.isBefore(expiresAt)) {
                throw new BadJwtException("refused");
            }
            return Jwt.withTokenValue(token).header("alg", "RS256").subject("u1").expiresAt(expiresAt).build();
        };
        decoder = new VerifiedTokens(expiry, time).before(signature);
    }

    @Test
    void checksASignatureOnceForManyRequests() {
        for (int i = 0; i < 10; i++) {
            assertThat(decoder.decode("good").getSubject()).isEqualTo("u1");
        }
        decoder.decode("good 2");

        assertThat(checks).hasValue(2);
    }

    @Test
    void refusesARememberedTokenOnceItHasExpired() {
        decoder.decode("good");
        time.now = time.now.plus(Duration.ofSeconds(181));

        assertThatThrownBy(() -> decoder.decode("good")).isInstanceOf(BadJwtException.class);
    }

    @Test
    void neverRemembersARefusedToken() {
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> decoder.decode("forged")).isInstanceOf(BadJwtException.class);
        }

        assertThat(checks).hasValue(2);
    }

    @Test
    void sharesCheckedTokensOnlyBetweenThoseWhoTrustTheSameKeys() {
        JwtTimestampValidator any = new JwtTimestampValidator();
        VerifiedTokens.trusting("keys a", any, time)
                .remember("t", Jwt.withTokenValue("t").header("alg", "ES256").subject("u1").build());

        assertThat(VerifiedTokens.trusting("keys a", any, time).find("t")).isPresent();
        assertThat(VerifiedTokens.trusting("keys b", any, time).find("t")).isEmpty();
        assertThat(new VerifiedTokens(any, time).find("t")).isEmpty();
    }

    @Test
    void checksTheSignatureAgainAfterAWhile() {
        VerifiedTokens verified = new VerifiedTokens(new JwtTimestampValidator(), time);
        verified.remember("t", Jwt.withTokenValue("t").header("alg", "RS256").subject("u1").build());
        assertThat(verified.find("t")).isPresent();

        time.now = time.now.plus(VerifiedTokens.KEEP);
        assertThat(verified.find("t")).isEmpty();
    }
}
