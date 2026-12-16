package com.jobradar.ingestion.infra.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Fixtures.FakeHttp;
import com.jobradar.ingestion.support.MutableClock;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RobotsCacheTests {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-10T12:00:00Z"));
    private final FakeHttp http = new FakeHttp();
    private final RobotsCache robots = new RobotsCache(http, Fixtures.noWaitLimiter(), clock, Duration.ofHours(12), 0);

    @Test
    void obeysTheRulesForOurAgentAndCachesThemPerHost() {
        http.on("https://acme.com/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /private\n"));

        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isTrue();
        assertThat(robots.allows(URI.create("https://acme.com/private/1"))).isFalse();
        assertThat(http.requested).containsExactly("https://acme.com/robots.txt");
    }

    @Test
    void rulesNamingOurBotWin() {
        http.on("https://acme.com/robots.txt",
                FetchResponse.ok("User-agent: JobRadarBot\nDisallow: /\n\nUser-agent: *\nAllow: /\n"));

        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isFalse();
    }

    @Test
    void aMissingRobotsTxtAllowsEverything() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));

        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isTrue();
    }

    @Test
    void anUnreachableRobotsTxtDisallowsForAWhile() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(503));
        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isFalse();

        http.on("https://acme.com/robots.txt", FetchResponse.ok(""));
        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isFalse();
        clock.advance(Duration.ofMinutes(11));
        assertThat(robots.allows(URI.create("https://acme.com/careers/1"))).isTrue();
    }

    @Test
    void theCacheExpires() {
        http.on("https://acme.com/robots.txt", FetchResponse.ok(""));
        robots.allows(URI.create("https://acme.com/a"));
        clock.advance(Duration.ofHours(13));
        robots.allows(URI.create("https://acme.com/b"));

        assertThat(http.requested).hasSize(2);
    }
}
