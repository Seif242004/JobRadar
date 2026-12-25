package com.jobradar.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.ingestion.application.SourceService;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.application.port.SourceRunStore;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.JdkHttpFetcher;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.source.GreenhouseConnector;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Greenhouse board served by a local stub is polled into real Postgres; the outbox externalizes
 * {@code posting.ingested} to real Kafka with the freshness header; two empty runs close the jobs.
 */
@SpringBootTest(properties = "jobradar.ingestion.seed-sources=false")
@AutoConfigureMockMvc
@Testcontainers
class IngestionFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final AtomicReference<String> BOARD = new AtomicReference<>(fixture("greenhouse/gitlab.json"));
    static final HttpServer STUB = stub();
    static final String KEY = "greenhouse:gitlab";

    /** The real connector, pointed at the stub instead of boards-api.greenhouse.io. */
    @TestBean(name = "greenhouseConnector", methodName = "stubbedGreenhouse")
    GreenhouseConnector greenhouse;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    SourceStore sources;

    @Autowired
    SourceRunStore runs;

    @Autowired
    PostingStore postings;

    @Autowired
    SourceService sourceService;

    static GreenhouseConnector stubbedGreenhouse() {
        JsonFetch json = new JsonFetch(new JdkHttpFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5), true),
                HostRateLimiter.realTime(Clock.systemUTC()), JSON);
        return new GreenhouseConnector(json, "http://localhost:" + STUB.getAddress().getPort() + "/v1/boards/");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("jobradar.security.jwks-uri", () -> "http://localhost:" + STUB.getAddress().getPort() + "/jwks");
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
    }

    @Test
    void aBoardIsIngestedPublishedSearchableAndClosedWhenItsJobsDisappear() throws Exception {
        sources.upsert(new SourceDefinition(KEY, "greenhouse",
                new SourceConfig(Map.of("boardToken", "gitlab", "companyName", "GitLab")), false, "PT1H", 0, null, null));
        int jobs = JSON.readTree(BOARD.get()).path("jobs").size();

        try (KafkaConsumer<String, String> consumer = consumer()) {
            consumer.subscribe(List.of(Topics.POSTING));

            runAndWait();
            assertThat(jdbc.sql("select count(*) from posting where source = 'greenhouse' and closed_at is null")
                    .query(Long.class).single()).isEqualTo(jobs);
            assertThat(jdbc.sql("select count(*) from company where normalized_name = 'gitlab'")
                    .query(Long.class).single()).isEqualTo(1);

            // Read again unchanged: marked as seen, not stored again.
            String stored = "select string_agg(id || ':' || listing_hash || ':' || coalesce(pg_column_size(description), 0),"
                    + " ',' order by id) from posting where source = 'greenhouse'";
            String before = jdbc.sql(stored).query(String.class).single();
            Instant secondRun = Instant.now();
            runAndWait();
            assertThat(jdbc.sql(stored).query(String.class).single()).isEqualTo(before);
            assertThat(jdbc.sql("select updated from source_run order by started_at desc limit 1")
                    .query(Integer.class).single()).isZero();
            assertThat(jdbc.sql("select count(*) from posting where last_seen_at >= :at")
                    .param("at", java.sql.Timestamp.from(secondRun)).query(Long.class).single()).isEqualTo(jobs);

            // A listing merged into another source's posting is found under its own id.
            UUID canonical = postings.findListed("greenhouse", List.of(jdbc.sql(
                    "select external_id from posting where source = 'greenhouse' limit 1").query(String.class).single()))
                    .values().iterator().next().postingId();
            postings.recordAlias("himalayas", "h-1", canonical, "first");
            postings.recordAlias("himalayas", "h-1", canonical, "second");
            assertThat(postings.findListed("himalayas", List.of("h-1", "h-2"))).containsOnlyKeys("h-1")
                    .hasEntrySatisfying("h-1", l -> {
                        assertThat(l.postingId()).isEqualTo(canonical);
                        assertThat(l.fingerprint()).isEqualTo("second");
                        assertThat(l.sourceKey()).isEqualTo(KEY);
                        assertThat(l.alias()).isTrue();
                        assertThat(l.open()).isTrue();
                    });

            // The apply-link check's queries: a complete-listing type is skipped, a recorded check waits.
            Instant now = Instant.now();
            assertThat(postings.findLinksToCheck(Set.of("greenhouse"), now, now, 5)).isEmpty();
            List<PostingStore.LinkToCheck> due = postings.findLinksToCheck(Set.of(), now, now, 5);
            assertThat(due).hasSize(Math.min(5, jobs)).allSatisfy(l -> assertThat(l.misses()).isZero());
            postings.recordLinkCheck(due.getFirst().id(), now, 1);
            assertThat(postings.findLinksToCheck(Set.of(), now.minusSeconds(60), now.minusSeconds(60), jobs))
                    .extracting(PostingStore.LinkToCheck::id).doesNotContain(due.getFirst().id());
            assertThat(postings.findLinksToCheck(Set.of(), now.minusSeconds(60), now.plusSeconds(60), jobs))
                    .filteredOn(l -> l.id().equals(due.getFirst().id()))
                    .singleElement().extracting(PostingStore.LinkToCheck::misses).isEqualTo(1);

            List<ConsumerRecord<String, String>> ingested = awaitEvents(consumer, PostingIngested.TYPE, jobs);
            ConsumerRecord<String, String> first = ingested.getFirst();
            Header freshness = first.headers().lastHeader("freshness");
            assertThat(freshness).isNotNull();
            assertThat(new String(freshness.value(), StandardCharsets.UTF_8)).isIn("hot", "backlog");
            JsonNode envelope = JSON.readTree(first.value());
            assertThat(envelope.path("data").path("source").asString()).isEqualTo("greenhouse");
            assertThat(first.key()).isEqualTo(envelope.path("data").path("postingId").asString());

            mvc.perform(get("/postings").param("source", "greenhouse").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(jobs));

            mvc.perform(post("/postings/manual").with(user()).header("Idempotency-Key", "flow-1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"text\":\"We're hiring: QA Engineer\\nLocation: Giza\\nSend your CV to jobs@acme.com\","
                                    + "\"companyName\":\"Acme\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.applyChannel").value("EMAIL"));
            mvc.perform(get("/postings").param("q", "\"qa engineer\"").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].companyName").value("Acme"));

            BOARD.set("{\"jobs\":[]}");
            runAndWait();
            runAndWait();
            assertThat(jdbc.sql("select count(*) from posting where source = 'greenhouse' and close_reason = 'disappeared'")
                    .query(Long.class).single()).isEqualTo(jobs);
            awaitEvents(consumer, PostingClosed.TYPE, jobs);
        }
        assertThat(jdbc.sql("select count(*) from event_publication where completion_date is null")
                .query(Long.class).single()).isZero();

        // A pause from the Sources page survives the next start, when configuration is upserted again.
        sources.upsert(new SourceDefinition(KEY, "greenhouse", SourceConfig.EMPTY, true, "PT1H", 0, null, null));
        sources.setPaused(KEY, true);
        sources.upsert(new SourceDefinition(KEY, "greenhouse", SourceConfig.EMPTY, true, "PT1H", 0, null, null));
        assertThat(sources.findByKey(KEY).orElseThrow().enabled()).isFalse();
        assertThat(sources.pausedKeys()).containsExactly(KEY);

        Instant earlier = Instant.parse("2020-01-01T00:00:00Z");
        runs.start(KEY, earlier);
        assertThat(runs.latestOfAll().get(KEY)).isEqualTo(runs.latest(KEY).orElseThrow());
        UUID newest = runs.start(KEY, Instant.parse("2099-01-01T00:00:00Z"));
        assertThat(runs.latestOfAll().get(KEY).id()).isEqualTo(newest);
        sources.setPaused(KEY, false);
        assertThat(sources.findByKey(KEY).orElseThrow().enabled()).isTrue();
    }

    private void runAndWait() {
        UUID runId = sourceService.trigger(KEY);
        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql("select status from source_run where id = :id")
                .param("id", runId).query(String.class).single().equals("SUCCEEDED"));
    }

    private static List<ConsumerRecord<String, String>> awaitEvents(KafkaConsumer<String, String> consumer, String type, int count) {
        List<ConsumerRecord<String, String>> matching = new ArrayList<>();
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                if (type.equals(JSON.readTree(record.value()).path("type").asString())) {
                    matching.add(record);
                }
            }
            return matching.size() >= count;
        });
        return matching;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("roles", List.of("USER")));
    }

    private static KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "ingestion-flow-it", ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
    }

    private static HttpServer stub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/v1/boards/gitlab/jobs", IngestionFlowIT::board);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void board(HttpExchange exchange) throws IOException {
        byte[] body = BOARD.get().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String fixture(String path) {
        try (InputStream in = IngestionFlowIT.class.getResourceAsStream("/fixtures/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
