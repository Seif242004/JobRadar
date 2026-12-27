package com.jobradar.ingestion.infra.http;

import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.RobotsRules;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * robots.txt per host, fetched once and kept for {@code ttl}. Applies to pages we scrape (pasted
 * job links), not to the documented JSON APIs of the ATS vendors.
 *
 * <p>Per RFC 9309: a missing robots.txt (4xx) allows everything; one that cannot be fetched (5xx,
 * no answer) disallows everything until the next attempt, because we cannot know what it says.
 */
public class RobotsCache {

    /** The product token matched against {@code User-agent} lines. */
    public static final String AGENT_TOKEN = "JobRadarBot";
    /** How long an unreachable robots.txt blocks a host before we look again. */
    private static final Duration FAILURE_TTL = Duration.ofMinutes(10);

    private record Entry(String robotsTxt, boolean reachable, Instant expiresAt) {}

    private final ConcurrentMap<String, Entry> byHost = new ConcurrentHashMap<>();
    private final HttpFetcher http;
    private final HostRateLimiter limiter;
    private final Clock clock;
    private final Duration ttl;
    private final int perMinute;

    public RobotsCache(HttpFetcher http, HostRateLimiter limiter, Clock clock, Duration ttl, int perMinute) {
        this.http = http;
        this.limiter = limiter;
        this.clock = clock;
        this.ttl = ttl;
        this.perMinute = perMinute;
    }

    public boolean allows(URI page) {
        if (page.getHost() == null) {
            return false;
        }
        Entry entry = entry(page);
        if (!entry.reachable()) {
            return false;
        }
        String path = page.getRawPath() == null || page.getRawPath().isEmpty() ? "/" : page.getRawPath();
        if (page.getRawQuery() != null) {
            path = path + "?" + page.getRawQuery();
        }
        return entry.robotsTxt() == null || RobotsRules.allows(entry.robotsTxt(), AGENT_TOKEN, path);
    }

    private Entry entry(URI page) {
        String origin = page.getScheme().toLowerCase(Locale.ROOT) + "://" + page.getRawAuthority().toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        Entry cached = byHost.get(origin);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached;
        }
        Entry fresh = fetch(origin, page.getHost(), now);
        byHost.put(origin, fresh);
        return fresh;
    }

    private Entry fetch(String origin, String host, Instant now) {
        try {
            limiter.acquire(host, perMinute);
            FetchResponse response = http.get(URI.create(origin + "/robots.txt"),
                    Map.of("Accept", "text/plain, */*;q=0.1")); // Workday answers a request for HTML with an empty page
            if (response.isSuccess()) {
                return new Entry(response.body(), true, now.plus(ttl));
            }
            if (response.status() >= 400 && response.status() < 500) {
                return new Entry(null, true, now.plus(ttl));
            }
            return new Entry(null, false, now.plus(FAILURE_TTL));
        } catch (SourceFetchException e) {
            return new Entry(null, false, now.plus(FAILURE_TTL));
        }
    }
}
