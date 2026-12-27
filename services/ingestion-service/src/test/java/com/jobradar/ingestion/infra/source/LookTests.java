package com.jobradar.ingestion.infra.source;

import com.jobradar.ingestion.infra.http.*;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "LIVE_SOURCES", matches = ".+")
class LookTests {
    @Test
    void look() throws Exception {
        Clock clock = Clock.systemUTC();
        var http = new JdkHttpFetcher(Duration.ofSeconds(10), Duration.ofSeconds(30), false);
        var limiter = HostRateLimiter.realTime(clock);
        var reader = new PublicBoardConnector("careers", http, limiter, new RobotsCache(http, limiter, clock, Duration.ofHours(1), 10), clock);
        StringBuilder out = new StringBuilder();
        for (String u : List.of("https://valeo.wd3.myworkdayjobs.com/robots.txt", "https://valeo.wd3.myworkdayjobs.com/valeo_jobs/siteMap.xml", "https://pwc.wd3.myworkdayjobs.com/robots.txt", "https://pfizer.wd1.myworkdayjobs.com/robots.txt")) {
            limiter.acquire(URI.create(u).getHost(), 10);
            var r = http.get(URI.create(u), Map.of("Accept", u.endsWith("robots.txt") ? "text/plain" : "text/html,application/xhtml+xml,application/xml"));
            String b = r.body().replaceAll("[\\r\\n]+", " ~ ");
            out.append("LOOK ").append(u).append(" ").append(r.status()).append(" ").append(b.length()).append(" ").append(b, 0, Math.min(1500, b.length())).append(" ... ").append(b.substring(Math.max(0, b.length() - 400))).append("\n");
        }
        Files.writeString(Path.of("target", "look.txt"), out);
    }
}
