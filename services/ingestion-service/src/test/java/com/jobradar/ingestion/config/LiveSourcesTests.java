package com.jobradar.ingestion.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.RobotsCache;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the real connectors on the real sites, for the sources whose key matches {@code LIVE_SOURCES}, and writes
 * what they found to {@code target/live-sources.md}. Never part of a build: the Sources workflow runs it by hand
 * after a new employer or reader is added.
 */
@EnabledIfEnvironmentVariable(named = "LIVE_SOURCES", matches = ".+")
class LiveSourcesTests {

    private record Read(String key, List<RawPosting> postings, String error, long millis) {}

    @Test
    void readsTheChosenSources() throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        for (PropertySource<?> yaml : new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml"))) {
            environment.getPropertySources().addLast(yaml);
        }
        IngestionProperties properties = Binder.get(environment).bind("jobradar.ingestion", IngestionProperties.class).get();
        Pattern chosen = Pattern.compile(System.getenv("LIVE_SOURCES"));

        ConnectorConfiguration wiring = new ConnectorConfiguration();
        Clock clock = Clock.systemUTC();
        HostRateLimiter limiter = wiring.hostRateLimiter(clock);
        HttpFetcher api = wiring.apiHttpFetcher(properties);
        HttpFetcher pages = wiring.pageHttpFetcher(properties);
        JsonFetch json = wiring.jsonFetch(api, limiter, JsonMapper.builder().build());
        RobotsCache robots = wiring.robotsCache(api, limiter, clock, properties);
        Map<String, SourceConnector> connectors = new LinkedHashMap<>();
        for (SourceConnector connector : List.of(wiring.careersConnector(pages, limiter, robots, clock),
                wiring.successFactorsConnector(pages, limiter, robots, clock),
                wiring.avatureConnector(pages, limiter, robots, clock), wiring.oracleRecruitingConnector(json, robots),
                wiring.mCloudConnector(json, robots),
                wiring.greenhouseConnector(json), wiring.smartRecruitersConnector(json),
                wiring.workableBoardConnector(json, clock), wiring.workableSearchConnector(json),
                wiring.himalayasConnector(json, properties),
                wiring.amazonJobsConnector(json, robots))) {
            connectors.put(connector.type(), connector);
        }

        List<Future<Read>> runs = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (IngestionProperties.Source seed : properties.sources()) {
                SourceConnector connector = connectors.get(seed.type());
                if (connector != null && chosen.matcher(seed.key()).find()) {
                    runs.add(threads.submit(() -> read(connector, new SourceDefinition(seed.key(), seed.type(),
                            new SourceConfig(seed.config()), true, seed.schedule(), seed.rateLimitPerMinute(), null, null))));
                }
            }
        }
        StringBuilder report = new StringBuilder("| Source | Jobs | Of the last 21 days | Seconds | Note |\n|---|---|---|---|---|\n");
        StringBuilder titles = new StringBuilder();
        long characters = 0;
        for (Future<Read> run : runs) {
            Read read = run.get();
            long empty = read.postings().stream().filter(p -> p.description() == null || p.description().length() < 200).count();
            long recent = read.postings().stream()
                    .filter(p -> p.postedAt() == null || p.postedAt().isAfter(Instant.now().minus(Duration.ofDays(21)))).count();
            report.append("| %s | %d | %d | %d | %s |%n".formatted(read.key(), read.postings().size(), recent, read.millis() / 1000,
                    read.error() != null ? read.error() : empty > 0 ? empty + " with little or no text" : ""));
            for (RawPosting p : read.postings()) {
                int length = p.description() == null ? 0 : p.description().length();
                characters += length;
                titles.append("- %s: %s | %s | %s | %s | %d characters | %s%n".formatted(read.key(), p.title(), p.companyName(),
                        p.location(), p.postedAt(), length, p.applyUrl()));
            }
        }
        report.append("%n%d characters of text in all%n%n".formatted(characters)).append(titles);
        Files.writeString(Path.of("target", "live-sources.md"), report);
        assertThat(runs).as("sources matching LIVE_SOURCES").isNotEmpty();
    }

    private static Read read(SourceConnector connector, SourceDefinition source) {
        long start = System.nanoTime();
        try {
            return new Read(source.key(), connector.fetch(source), null, Duration.ofNanos(System.nanoTime() - start).toMillis());
        } catch (RuntimeException e) {
            return new Read(source.key(), List.of(), e.getClass().getSimpleName() + ": " + e.getMessage(),
                    Duration.ofNanos(System.nanoTime() - start).toMillis());
        }
    }
}
