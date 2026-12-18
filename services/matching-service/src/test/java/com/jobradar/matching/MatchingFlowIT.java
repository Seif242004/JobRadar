package com.jobradar.matching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole flow against real Postgres (pgvector) and Kafka, with the four downstream services stubbed
 * by a local HTTP server: a profile arrives, a posting is ingested, the match is scored (with the
 * ranker down, so its heuristic stands in and the explanation says so), published, read back, closed, and erased.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(MatchingFlowIT.Topics_.class)
class MatchingFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final UUID USER = UUID.randomUUID();
    static final UUID BULLET = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();
    static final Instant FIRST_SEEN = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final List<String> CALLS = new CopyOnWriteArrayList<>();
    static final HttpServer STUBS = stubs();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void downstreams(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + STUBS.getAddress().getPort();
        registry.add("jobradar.matching.clients.profile-service", () -> base);
        registry.add("jobradar.matching.clients.ingestion-service", () -> base);
        registry.add("jobradar.matching.clients.llm-gateway", () -> base);
        registry.add("jobradar.matching.clients.ranker-service", () -> base);
        registry.add("jobradar.security.jwks-uri", () -> base + "/jwks");
        registry.add("jobradar.matching.embedding-refresh.enabled", () -> "false");
    }

    @AfterAll
    static void stopStubs() {
        STUBS.stop(0);
    }

    @Test
    void aPostingIsScoredForAUserPublishedShownClosedAndErased() throws Exception {
        try (var producer = producer(); var consumer = consumer()) {
            consumer.subscribe(List.of(Topics.MATCH));

            send(producer, Topics.PROFILE, new ProfileChanged(USER, Set.of(ProfileSection.BULLETS)));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select count(*) from bullet_embedding where user_id = :u and embedding is not null")
                    .param("u", USER).query(Long.class).single() == 1);

            send(producer, Topics.POSTING, new PostingIngested(POSTING, "greenhouse", "Acme", "Backend Engineering Intern",
                    "Cairo, Egypt", RemotePolicy.HYBRID, null, FIRST_SEEN, Freshness.HOT));

            List<JsonNode> scored = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> scored.add(JSON.readTree(r.value())));
                return scored.stream().anyMatch(e -> POSTING.toString().equals(e.path("data").path("postingId").asString()));
            });
            JsonNode event = scored.stream()
                    .filter(e -> POSTING.toString().equals(e.path("data").path("postingId").asString()))
                    .findFirst().orElseThrow();
            assertThat(event.path("type").asString()).isEqualTo("match.scored");
            assertThat(event.path("data").path("band").asString()).isEqualTo("HOT");
            // Embedding 100 and LLM 90; the ranker is down, so its heuristic stands in with its usual weight.
            double heuristic = event.path("data").path("rankerScore").asDouble();
            assertThat(heuristic).isBetween(50.0, 100.0);
            assertThat(event.path("data").path("fitScore").asDouble())
                    .isCloseTo(0.4 * 100 + 0.2 * heuristic + 0.4 * 90, within(1e-6));

            mvc.perform(get("/matches").param("band", "HOT").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()))
                    .andExpect(jsonPath("$.items[0].reason").value("Strong Java and Spring Boot match"))
                    .andExpect(jsonPath("$.items[0].kind").value("INTERNSHIP"))
                    .andExpect(jsonPath("$.items[0].seniority").value("STUDENT"))
                    .andExpect(jsonPath("$.items[0].country").value("Egypt"));
            // Every filter at once runs the real SQL, and one that rules the posting out empties the list.
            mvc.perform(get("/matches").with(user()).param("kind", "INTERNSHIP,WORKING_STUDENT")
                            .param("seniority", "STUDENT").param("country", "Egypt").param("remote", "HYBRID")
                            .param("field", "SOFTWARE").param("company", "acm").param("q", "backend")
                            .param("postedWithinDays", "7").param("students", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()));
            // The fit level follows the fit score alone (above 85 here), with its own filter and count.
            mvc.perform(get("/matches").with(user()).param("fit", "TOP"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()))
                    .andExpect(jsonPath("$.items[0].fitLevel").value("TOP"));
            mvc.perform(get("/matches").with(user()).param("fit", "GOOD"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches/stats").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.perFit.TOP").value(1))
                    .andExpect(jsonPath("$.perFit.POSSIBLE").value(0));
            mvc.perform(get("/matches").with(user()).param("kind", "FULL_TIME"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("country", "Germany").param("remoteAnywhere", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("salary", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches").with(user()).param("saved", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/matches/facets").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.countries.Egypt").value(1))
                    .andExpect(jsonPath("$.kinds.INTERNSHIP").value(1))
                    .andExpect(jsonPath("$.forStudents").value(1))
                    .andExpect(jsonPath("$.total").value(1));
            mvc.perform(get("/matches/{id}", POSTING).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.explanation.degraded[0]").value("ranker:unavailable"))
                    .andExpect(jsonPath("$.explanation.weights.ranker").value(0.2))
                    .andExpect(jsonPath("$.explanation.signals.llm").value(90.0))
                    .andExpect(jsonPath("$.explanation.bestBullets[0].text").value("Built a Spring Boot REST API"));
            // Ingestion's trust verdict is kept with the posting, flags included.
            assertThat(jdbc.sql("select array_to_string(trust_flags, ',') || ':' || low_trust from posting_embedding"
                    + " where posting_id = :p").param("p", POSTING).query(String.class).single())
                    .isEqualTo("VAGUE_DESCRIPTION:false");
            mvc.perform(get("/search/semantic").param("q", "spring internship").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].postingId").value(POSTING.toString()));

            send(producer, Topics.POSTING, new PostingClosed(POSTING, "expired"));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select closed_at is not null from posting_embedding where posting_id = :p")
                    .param("p", POSTING).query(Boolean.class).single());
            mvc.perform(get("/matches").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());

            send(producer, Topics.USER, new UserDeleted(USER));
            await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                    "select (select count(*) from match where user_id = :u) + (select count(*) from bullet_embedding where user_id = :u)")
                    .param("u", USER).query(Long.class).single() == 0);
        }
        assertThat(CALLS).contains("GET /internal/profiles/" + USER, "GET /internal/postings/" + POSTING, "POST /score");
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    private static void send(KafkaProducer<String, String> producer, String topic, DomainEvent event) throws Exception {
        producer.send(new ProducerRecord<>(topic, event.key(), JSON.writeValueAsString(EventEnvelope.of(event, "test")))).get();
    }

    private static KafkaProducer<String, String> producer() {
        return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()),
                new StringSerializer(), new StringSerializer());
    }

    private static KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "flow-it", ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
    }

    /** profile-service, ingestion-service, llm-gateway and ranker-service (which is down). */
    private static HttpServer stubs() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", MatchingFlowIT::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        CALLS.add(exchange.getRequestMethod() + " " + path);
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (path.equals("/internal/profiles/" + USER)) {
            respond(exchange, 200, """
                    {"userId":"%s","preferences":{"roles":["Backend Engineer"],"levels":["INTERN","JUNIOR"],
                     "cities":["Cairo"],"remote":["REMOTE","HYBRID","ONSITE"],"jobTypes":["INTERNSHIP","FULL_TIME"],
                     "maxPostingAgeDays":7,"maxYearsExperience":2,"timezone":"Africa/Cairo"},
                     "bullets":[{"id":"%s","text":"Built a Spring Boot REST API","tags":[]}],
                     "tracks":[],"watchlist":[]}
                    """.formatted(USER, BULLET));
        } else if (path.equals("/internal/postings/" + POSTING)) {
            respond(exchange, 200, """
                    {"id":"%s","source":"greenhouse","companyName":"Acme","title":"Backend Engineering Intern",
                     "location":"Cairo, Egypt","remotePolicy":"HYBRID","description":"Open to fresh graduates. Java and Spring Boot.",
                     "firstSeenAt":"%s","trust":{"score":0.9,"flags":["VAGUE_DESCRIPTION"],"lowTrust":false}}
                    """.formatted(POSTING, FIRST_SEEN));
        } else if (path.equals("/v1/embeddings")) {
            // Every text gets the same unit vector: cosine 1, so the embedding fit is 100.
            int count = JSON.readTree(body).path("inputs").size();
            String one = "[1.0" + ",0.0".repeat(1023) + "]";
            respond(exchange, 200, "{\"model\":\"stub-embed\",\"dimensions\":1024,\"vectors\":["
                    + String.join(",", Collections.nCopies(count, one)) + "]}");
        } else if (path.equals("/v1/chat")) {
            respond(exchange, 200, "{\"model\":\"stub-chat\",\"message\":{\"role\":\"assistant\",\"content\":"
                    + JSON.writeValueAsString("{\"fit\":90,\"reason\":\"Strong Java and Spring Boot match\"}") + "}}");
        } else if (path.equals("/score")) {
            respond(exchange, 503, "{\"title\":\"down\"}");
        } else {
            respond(exchange, 404, "{}");
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Created up front so the listeners find their topics at once. */
    @TestConfiguration
    static class Topics_ {

        @Bean
        NewTopic postingTopic() {
            return new NewTopic(Topics.POSTING, 1, (short) 1);
        }

        @Bean
        NewTopic profileTopic() {
            return new NewTopic(Topics.PROFILE, 1, (short) 1);
        }

        @Bean
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }

        @Bean
        NewTopic matchTopic() {
            return new NewTopic(Topics.MATCH, 1, (short) 1);
        }
    }
}
