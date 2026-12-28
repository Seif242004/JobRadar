package com.jobradar.tailoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.UserDeleted;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole flow against real Postgres and Kafka, with profile-service, ingestion-service and
 * llm-gateway stubbed by a local HTTP server and PDFs stored in a temporary directory: a HOT match
 * gets a one-page CV and a cv.tailored event, the user reads and downloads it, compares base CVs,
 * tailors again on demand with an Idempotency-Key, a service downloads the PDF, and user.deleted
 * erases rows and files.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(TailoringFlowIT.Topics_.class)
class TailoringFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final UUID USER = UUID.randomUUID();
    static final UUID POSTING = UUID.randomUUID();
    static final UUID BASE_CV = UUID.randomUUID();
    static final List<UUID> BULLETS = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID());
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final List<String> CALLS = new CopyOnWriteArrayList<>();
    static final HttpServer STUBS = stubs();
    static final Path STORAGE = tempDir();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void downstreams(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + STUBS.getAddress().getPort();
        registry.add("jobradar.tailoring.clients.profile-service", () -> base);
        registry.add("jobradar.tailoring.clients.ingestion-service", () -> base);
        registry.add("jobradar.tailoring.clients.llm-gateway", () -> base);
        registry.add("jobradar.tailoring.storage.local-dir", STORAGE::toString);
        // PDFBox, whether or not this machine has Typst, so the assertions below are stable.
        registry.add("jobradar.tailoring.typst-path", () -> "");
        registry.add("jobradar.security.jwks-uri", () -> base + "/jwks");
    }

    @AfterAll
    static void stopStubs() {
        STUBS.stop(0);
    }

    @Test
    void aHotMatchGetsAOnePageCvThatTheUserCanReadAndThatIsErasedWithTheUser() throws Exception {
        try (var producer = producer(); var consumer = consumer()) {
            consumer.subscribe(List.of(Topics.CV));

            send(producer, Topics.MATCH, new MatchScored(USER, POSTING, true, 88.0, 0.8, Band.HOT, 0.9, "fit", 4));

            List<JsonNode> tailored = new ArrayList<>();
            await().atMost(Duration.ofSeconds(60)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> tailored.add(JSON.readTree(r.value())));
                return !tailored.isEmpty();
            });
            JsonNode event = tailored.getFirst();
            assertThat(event.path("type").asString()).isEqualTo("cv.tailored");
            assertThat(event.path("data").path("userId").asString()).isEqualTo(USER.toString());
            assertThat(event.path("data").path("postingId").asString()).isEqualTo(POSTING.toString());
            String versionId = event.path("data").path("cvVersionId").asString();
            assertThat(event.path("data").path("pdfKey").asString()).isEqualTo("cv/" + USER + "/" + versionId + ".pdf");
            assertThat(event.path("data").path("atsScore").asDouble()).isPositive();
            assertThat(STORAGE.resolve("cv").resolve(USER.toString()).resolve(versionId + ".pdf")).exists();

            mvc.perform(get("/cv-versions").param("postingId", POSTING.toString()).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].id").value(versionId))
                    .andExpect(jsonPath("$.items[0].status").value("READY"))
                    .andExpect(jsonPath("$.items[0].trigger").value("AUTO"))
                    .andExpect(jsonPath("$.items[0].selectionMethod").value("LLM"))
                    .andExpect(jsonPath("$.items[0].baseCvId").value(BASE_CV.toString()))
                    .andExpect(jsonPath("$.items[0].pageCount").value(1))
                    .andExpect(jsonPath("$.items[0].companyName").value("Initech"));

            byte[] pdf = mvc.perform(get("/cv-versions/{id}/pdf", versionId).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andReturn().getResponse().getContentAsByteArray();
            try (PDDocument doc = Loader.loadPDF(pdf)) {
                assertThat(doc.getNumberOfPages()).isEqualTo(1);
                assertThat(new PDFTextStripper().getText(doc)).contains("JANE DOE",
                        "Built Spring Boot REST APIs in Java backed by PostgreSQL")
                        .doesNotContain("Led a team of 50 engineers");
            }
            // Someone else's token sees nothing.
            mvc.perform(get("/cv-versions/{id}", versionId).with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                    .andExpect(status().isNotFound());

            mvc.perform(get("/ats/{postingId}", POSTING).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.results[0].baseCvId").value(BASE_CV.toString()))
                    .andExpect(jsonPath("$.results[0].matchedKeywords").isNotEmpty());

            String body = "{\"postingId\":\"" + POSTING + "\"}";
            String onDemand = JSON.readTree(mvc.perform(post("/cv-versions").with(user())
                            .header("Idempotency-Key", "flow-1").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("READY"))
                    .andExpect(jsonPath("$.trigger").value("ON_DEMAND"))
                    .andReturn().getResponse().getContentAsString()).path("id").asString();
            mvc.perform(post("/cv-versions").with(user()).header("Idempotency-Key", "flow-1")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(onDemand));

            mvc.perform(get("/internal/cv-versions/{id}/pdf", onDemand)
                            .with(jwt().jwt(j -> j.subject("application-service").claim("scope", "internal"))))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF));

            // A second match.scored for the same posting does not tailor again.
            send(producer, Topics.MATCH, new MatchScored(USER, POSTING, true, 90.0, 0.8, Band.HOT, 0.9, "fit", 9));
            Thread.sleep(2000);
            assertThat(count("select count(*) from cv_version where user_id = :u")).isEqualTo(2);
            assertThat(count("select count(*) from processed_event")).isEqualTo(2);

            send(producer, Topics.USER, new UserDeleted(USER));
            await().atMost(Duration.ofSeconds(30)).until(() -> count(
                    "select (select count(*) from cv_version where user_id = :u)"
                            + " + (select count(*) from ats_report where user_id = :u)"
                            + " + (select count(*) from tailor_request where user_id = :u)") == 0);
            await().atMost(Duration.ofSeconds(10)).until(() -> !Files.exists(STORAGE.resolve("cv/" + USER)));
        }
        assertThat(CALLS).contains("GET /internal/profiles/" + USER, "GET /internal/postings/" + POSTING,
                "POST /v1/chat");
    }

    private long count(String sql) {
        return jdbc.sql(sql).paramSource(Map.of("u", USER)).query(Long.class).single();
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    private static void send(KafkaProducer<String, String> producer, String topic, DomainEvent event) throws Exception {
        producer.send(new ProducerRecord<>(topic, event.key(), JSON.writeValueAsString(EventEnvelope.of(event, "test"))))
                .get();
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

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("tailoring-it");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** profile-service, ingestion-service and llm-gateway. */
    private static HttpServer stubs() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", TailoringFlowIT::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        CALLS.add(exchange.getRequestMethod() + " " + path);
        exchange.getRequestBody().readAllBytes();
        if (path.equals("/internal/profiles/" + USER)) {
            respond(exchange, 200, """
                    {"userId":"%s","preferences":{"aiConsent":true},
                     "header":{"fullName":"Jane Doe","headline":"Computer engineering student",
                       "email":"jane@example.com","location":"Cairo, Egypt",
                       "education":[{"school":"German University in Cairo","degree":"B.Sc. Computer Engineering",
                         "start":"2021","end":"2026"}],
                       "groups":[{"name":"Acme","dates":"2025","subtitle":"Backend Intern"}]},
                     "bullets":[
                       {"id":"%s","section":"experience","group":"Acme","status":"ACTIVE","priority":5,"position":0,
                        "text":"Built Spring Boot REST APIs in Java backed by PostgreSQL","skills":["Java"]},
                       {"id":"%s","section":"experience","group":"Acme","status":"ACTIVE","priority":4,"position":1,
                        "text":"Containerised four services with Docker"},
                       {"id":"%s","section":"skills","status":"ACTIVE","position":2,
                        "text":"Languages: Java, Python, SQL"},
                       {"id":"%s","section":"experience","group":"Acme","status":"DRAFT","priority":5,"position":3,
                        "text":"Led a team of 50 engineers at Google"}],
                     "baseCvs":[{"id":"%s","name":"Backend","bulletIds":["%s","%s","%s"]}],
                     "tracks":[]}
                    """.formatted(USER, BULLETS.get(0), BULLETS.get(1), BULLETS.get(2), BULLETS.get(3), BASE_CV,
                    BULLETS.get(0), BULLETS.get(1), BULLETS.get(2)));
        } else if (path.equals("/internal/postings/" + POSTING)) {
            respond(exchange, 200, """
                    {"id":"%s","title":"Backend Engineering Intern","companyName":"Initech","location":"Cairo",
                     "description":"Java services with Spring Boot on PostgreSQL, shipped with Docker and Kubernetes."}
                    """.formatted(POSTING));
        } else if (path.equals("/v1/chat")) {
            respond(exchange, 200, "{\"model\":\"stub-chat\",\"message\":{\"role\":\"assistant\",\"content\":"
                    + JSON.writeValueAsString("{\"bulletIds\":[\"b1\",\"b2\",\"b3\"],\"headlineId\":null}") + "}}");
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
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }

        @Bean
        NewTopic matchTopic() {
            return new NewTopic(Topics.MATCH, 1, (short) 1);
        }

        @Bean
        NewTopic cvTopic() {
            return new NewTopic(Topics.CV, 1, (short) 1);
        }
    }
}
