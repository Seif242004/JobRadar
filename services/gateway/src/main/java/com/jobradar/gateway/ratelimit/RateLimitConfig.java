package com.jobradar.gateway.ratelimit;

import com.jobradar.gateway.config.GatewayProperties;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.headers.TrustedProxies;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Two Redis token buckets: a generous one per user (or per IP for anonymous calls), and a strict one
 * per IP for {@code /api/auth/**}, which guards password guessing and sign-up abuse. Both fail open
 * when Redis is down (see {@link FailOpenRateLimiter}).
 *
 * <p>The {@link RedisRateLimiter}s are beans because they look up the Redis template and the Lua
 * script from the application context; the routes use their fail-open wrappers. With
 * {@code jobradar.gateway.rate-limit-store=memory} the same buckets live in this process instead
 * ({@link LocalRateLimiter}).
 */
@Configuration(proxyBeanMethods = false)
public class RateLimitConfig {

    private static final String STORE = "jobradar.gateway.rate-limit-store";

    @Bean
    @Primary
    @ConditionalOnProperty(name = STORE, havingValue = "redis", matchIfMissing = true)
    RedisRateLimiter userRedisRateLimiter(GatewayProperties properties) {
        return redisRateLimiter(properties.rateLimit().user());
    }

    @Bean
    @ConditionalOnProperty(name = STORE, havingValue = "redis", matchIfMissing = true)
    RedisRateLimiter authRedisRateLimiter(GatewayProperties properties) {
        return redisRateLimiter(properties.rateLimit().auth());
    }

    // Beans of their own: Spring Cloud Gateway only offers its rate limiter filter when a RateLimiter bean exists.
    @Bean
    @Primary
    @ConditionalOnProperty(name = STORE, havingValue = "memory")
    LocalRateLimiter userLocalRateLimiter(GatewayProperties properties) {
        return new LocalRateLimiter(properties.rateLimit().user());
    }

    @Bean
    @ConditionalOnProperty(name = STORE, havingValue = "memory")
    LocalRateLimiter authLocalRateLimiter(GatewayProperties properties) {
        return new LocalRateLimiter(properties.rateLimit().auth());
    }

    @Bean
    @ConditionalOnProperty(name = STORE, havingValue = "memory")
    RateLimiters localRateLimiters(@Qualifier("userLocalRateLimiter") LocalRateLimiter user,
            @Qualifier("authLocalRateLimiter") LocalRateLimiter auth) {
        return new RateLimiters(user, auth);
    }

    @Bean
    @ConditionalOnProperty(name = STORE, havingValue = "redis", matchIfMissing = true)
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

    /** The limiters the routes use. */
    public record RateLimiters(RateLimiter<Object> user, RateLimiter<Object> auth) {}
}
