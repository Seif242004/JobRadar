package com.jobradar.gateway.ratelimit;

import com.jobradar.gateway.config.GatewayProperties;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.headers.TrustedProxies;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Two Redis token buckets: a generous one per user (or per IP for anonymous calls), and a strict one
 * per IP for {@code /api/auth/**}, which guards password guessing and sign-up abuse. Both fail open
 * when Redis is down (see {@link FailOpenRateLimiter}).
 *
 * <p>The {@link RedisRateLimiter}s are beans because they look up the Redis template and the Lua
 * script from the application context; the routes use their fail-open wrappers.
 */
@Configuration(proxyBeanMethods = false)
public class RateLimitConfig {

    @Bean
    @Primary
    RedisRateLimiter userRedisRateLimiter(GatewayProperties properties) {
        return redisRateLimiter(properties.rateLimit().user());
    }

    @Bean
    RedisRateLimiter authRedisRateLimiter(GatewayProperties properties) {
        return redisRateLimiter(properties.rateLimit().auth());
    }

    @Bean
    RateLimiters rateLimiters(@Qualifier("userRedisRateLimiter") RedisRateLimiter user,
            @Qualifier("authRedisRateLimiter") RedisRateLimiter auth,
            @Value("${jobradar.gateway.rate-limit-timeout:PT0.5S}") Duration timeout) {
        Clock clock = Clock.systemUTC();
        Duration warnEvery = Duration.ofMinutes(1);
        return new RateLimiters(new FailOpenRateLimiter("user", user, timeout, warnEvery, clock),
                new FailOpenRateLimiter("auth", auth, timeout, warnEvery, clock));
    }

    @Bean
    ClientAddress clientAddress(@Value("${jobradar.gateway.trusted-proxies:}") String trustedProxies) {
        if (trustedProxies == null || trustedProxies.isBlank()) {
            return new ClientAddress(address -> false);
        }
        TrustedProxies trusted = TrustedProxies.from(trustedProxies);
        return new ClientAddress(trusted::isTrusted);
    }

    /** The default resolver, also picked up by Spring Cloud Gateway's own rate limiter filter factory. */
    @Bean
    @Primary
    KeyResolver userOrIpKeyResolver(ClientAddress clientAddress) {
        return ClientKeyResolver.userOrIp(clientAddress);
    }

    @Bean
    KeyResolver ipKeyResolver(ClientAddress clientAddress) {
        return ClientKeyResolver.ip(clientAddress);
    }

    private static RedisRateLimiter redisRateLimiter(GatewayProperties.Bucket bucket) {
        return new RedisRateLimiter(bucket.replenishRate(), bucket.burstCapacity(), bucket.requestedTokens());
    }

    /** The fail-open limiters the routes use. */
    public record RateLimiters(FailOpenRateLimiter user, FailOpenRateLimiter auth) {}
}
