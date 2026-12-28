package com.jobradar.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.application.application.InterviewReminder;
import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.InterviewSoon;
import com.jobradar.contracts.events.UserDeleted;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The application lifecycle against real Postgres and Kafka, with profile-, ingestion- and
 * tailoring-service stubbed by a local JDK HttpServer and the log sender writing .eml files: cv.tailored
 * fills the review queue, a bulk approval sends one email, opens one apply link and stops at the daily cap,
 * a second approval sends nothing, outcomes and stats, the outbox's application events, and erasure.
 */
@SpringBootTest(properties = {"jobradar.security.jwks-uri=http://localhost:1/jwks",
        "jobradar.applications.sender=log", "jobradar.applications.maintenance.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
@Import(ApplicationFlowIT.KafkaTopics.class)
class ApplicationFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final UUID USER = UUID.randomUUID();
    static final UUID EMAIL_POSTING = UUID.randomUUID();
    static final UUID WEB_POSTING = UUID.randomUUID();
    static final UUID SECOND_EMAIL_POSTING = UUID.randomUUID();
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final byte[] PDF = "%PDF-1.7 tailored cv".getBytes(StandardCharsets.US_ASCII);
    static final Path MAIL_DIR = tempDir();
    static final Downstreams DOWNSTREAMS = new Downstreams();

    @Autowired
    MockMvc mvc;

    @Autowired
    InterviewReminder interviews;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void downstreams(DynamicPropertyRegistry registry) {
        registry.add("jobradar.clients.profile-service", DOWNSTREAMS::baseUrl);
        registry.add("jobradar.clients.ingestion-service", DOWNSTREAMS::baseUrl);
        registry.add("jobradar.clients.tailoring-service", DOWNSTREAMS::baseUrl);
        registry.add("jobradar.applications.log.dir", MAIL_DIR::toString);
    }

    @AfterAll
    static void stopDownstreams() {
        DOWNSTREAMS.close();
    }

    @Test
    void fullApplicationLifecycle() throws Exception {
        try (KafkaConsumer<String, String> applicationEvents = consumer()) {
            applicationEvents.subscribe(List.of(Topics.APPLICATION));

            // tailoring-service announces three tailored CVs: three proposals wait in the review queue.
            send(new CvTailored(USER, EMAIL_POSTING, UUID.randomUUID(), 0.86, "cv/1.pdf"));
            send(new CvTailored(USER, WEB_POSTING, UUID.randomUUID(), 0.80, "cv/2.pdf"));
            send(new CvTailored(USER, SECOND_EMAIL_POSTING, UUID.randomUUID(), 0.75, "cv/3.pdf"));
            await().atMost(Duration.ofSeconds(30)).until(() -> count("application") == 3);
            JsonNode queue = body(mvc.perform(get("/applications").param("status", "PROPOSED").with(user()))
                    .andExpect(status().isOk()));
            assertThat(queue.get("items")).hasSize(3);
            String first = idFor(queue, EMAIL_POSTING);
            String web = idFor(queue, WEB_POSTING);
            String second = idFor(queue, SECOND_EMAIL_POSTING);
            assertThat(Files.list(MAIL_DIR).count()).as("nothing is sent before approval").isZero();

            // Bulk approval in order: the first email goes out, the web posting opens its apply link, and the
            // second email hits today's cap of 1 and stays in the queue.
            mvc.perform(post("/applications/approve").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ids\": [\"%s\", \"%s\", \"%s\"]}".formatted(first, web, second)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.results[0].outcome").value("SENT"))
                    .andExpect(jsonPath("$.results[0].application.status").value("SENT"))
                    .andExpect(jsonPath("$.results[1].outcome").value("APPROVED"))
                    .andExpect(jsonPath("$.results[1].application.applyUrl").value("https://careers.acme.example/jobs/2"))
                    .andExpect(jsonPath("$.results[2].outcome").value("CAP_REACHED"))
                    .andExpect(jsonPath("$.results[2].status").value(409))
                    .andExpect(jsonPath("$.results[2].type").value("https://jobradar.dev/problems/daily-cap-reached"))
                    .andExpect(jsonPath("$.capReached").value(true))
                    .andExpect(jsonPath("$.dailyCap").value(1));
            mvc.perform(post("/applications/{id}/approve", second).with(user()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/daily-cap-reached"))
                    .andExpect(jsonPath("$.approvedToday").value(1));

            // Exactly one email, to the posting's address, with the tailored PDF attached.
            List<Path> sent = mails();
            assertThat(sent).hasSize(1);
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()),
                    Files.newInputStream(sent.getFirst()));
            assertThat(message.getAllRecipients()[0].toString()).isEqualTo("jobs@acme.example");
            assertThat(message.getSubject()).contains("Backend Engineer");
            Part attachment = ((MimeMultipart) message.getContent()).getBodyPart(1);
            try (InputStream in = attachment.getInputStream()) {
                assertThat(in.readAllBytes()).isEqualTo(PDF);
            }

            // Approving again (a double click, a retry with a key) never sends twice.
            mvc.perform(post("/applications/{id}/approve", first).with(user()).header("Idempotency-Key", "retry-1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcome").value("UNCHANGED"));
            mvc.perform(post("/applications/{id}/approve", first).with(user()).header("Idempotency-Key", "retry-1"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Idempotent-Replayed", "true"));
            assertThat(mails()).hasSize(1);

            // The user records the reply and the interview; the tracker keeps the history
            // (proposed, approved, sent, replied, interview).
            mvc.perform(post("/applications/{id}/status", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\": \"REPLIED\"}"))
                    .andExpect(status().isOk());
            mvc.perform(post("/applications/{id}/status", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\": \"INTERVIEW\", \"note\": \"Tuesday 11:00\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("INTERVIEW"));
            mvc.perform(get("/applications/{id}", first).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.history.length()").value(5))
                    .andExpect(jsonPath("$.history[4].note").value("Tuesday 11:00"));
            // Dropped on the wrong stage: taken back, history row and all. Notes and the interview time stay.
            mvc.perform(put("/applications/{id}/notes", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"notes\": \"Ask about the team\"}")).andExpect(status().isOk());
            mvc.perform(put("/applications/{id}/interview", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"at\": \"2027-01-05T09:00:00Z\"}")).andExpect(status().isOk());
            mvc.perform(post("/applications/{id}/status", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\": \"REJECTED\"}")).andExpect(status().isOk());
            mvc.perform(post("/applications/{id}/undo", first).with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("INTERVIEW"));
            mvc.perform(get("/applications/{id}", first).with(user()))
                    .andExpect(jsonPath("$.history.length()").value(5))
                    .andExpect(jsonPath("$.notes").value("Ask about the team"))
                    .andExpect(jsonPath("$.interviewAt").value("2027-01-05T09:00:00Z"));
            mvc.perform(get("/applications/stats").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.dailyCap").value(1))
                    .andExpect(jsonPath("$.approvedToday").value(1))
                    .andExpect(jsonPath("$.interviewsWithin21Days").value(1));

            // An interview within a day is announced once, and one further off not yet.
            assertThat(interviews.announceDue()).isZero();
            mvc.perform(put("/applications/{id}/interview", first).with(user()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"at\": \"" + Instant.now().plus(Duration.ofHours(20)) + "\"}")).andExpect(status().isOk());
            assertThat(interviews.announceDue()).isOne();
            assertThat(interviews.announceDue()).isZero();

            // The outbox delivered the lifecycle to Kafka.
            List<String> types = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                applicationEvents.poll(Duration.ofMillis(500)).forEach(r -> types.add(JSON.readTree(r.value())
                        .get("type").asString()));
                return types.stream().filter(ApplicationProposed.TYPE::equals).count() == 3
                        && types.contains(ApplicationSent.TYPE)
                        && types.contains(InterviewSoon.TYPE)
                        && types.stream().filter(ApplicationApproved.TYPE::equals).count() == 2
                        && types.stream().filter(ApplicationStatusChanged.TYPE::equals).count() >= 2;
            });
            assertThat(types).filteredOn(ApplicationSent.TYPE::equals).hasSize(1);

            // Leaving erases every row of the user.
            send(new UserDeleted(USER));
            await().atMost(Duration.ofSeconds(30)).until(() -> count("application") == 0);
            assertThat(count("follow_up")).isZero();
            assertThat(count("cv_version_ref")).isZero();
        }
    }

    private static String idFor(JsonNode page, UUID postingId) {
        for (JsonNode item : page.get("items")) {
            if (item.get("postingId").asString().equals(postingId.toString())) {
                return item.get("id").asString();
            }
        }
        throw new AssertionError("no application for posting " + postingId);
    }

    private static List<Path> mails() throws IOException {
        try (Stream<Path> files = Files.list(MAIL_DIR)) {
            return files.filter(f -> f.toString().endsWith(".eml")).toList();
        }
    }

    private long count(String table) {
        // Table names come from this test only.
        return jdbc.sql("select count(*) from " + table + " where user_id = :id").param("id", USER)
                .query(Long.class).single();
    }

    private static JsonNode body(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    private static void send(DomainEvent event) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(event.topic(), event.key(),
                    JSON.writeValueAsString(EventEnvelope.of(event, "it")))).get();
        }
    }

    private static KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "application-flow-it",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("jobradar-it-mail");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** profile-, ingestion- and tailoring-service's internal endpoints, on one local port. */
    static final class Downstreams implements AutoCloseable {

        private final HttpServer server;
        private final Map<String, String> postings = new ConcurrentHashMap<>();

        Downstreams() {
            postings.put(EMAIL_POSTING.toString(), posting(EMAIL_POSTING, "Backend Engineer", "EMAIL",
                    "jobs@acme.example", null));
            postings.put(WEB_POSTING.toString(), posting(WEB_POSTING, "Platform Engineer", "WEB", null,
                    "https://careers.acme.example/jobs/2"));
            postings.put(SECOND_EMAIL_POSTING.toString(), posting(SECOND_EMAIL_POSTING, "Java Developer", "EMAIL",
                    "hr@globex.example", null));
            try {
                server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            server.createContext("/internal/profiles/", ex -> json(ex, """
                    {"userId":"%s","header":{"fullName":"Seif Tamer","email":"seif@example.com"},
                     "preferences":{"dailyApplicationCap":1,"timezone":"Africa/Cairo"}}""".formatted(USER)));
            server.createContext("/internal/postings/", ex -> {
                String id = ex.getRequestURI().getPath().substring("/internal/postings/".length());
                String posting = postings.get(id);
                if (posting == null) {
                    reply(ex, 404, "application/problem+json", "{}".getBytes(StandardCharsets.UTF_8));
                } else {
                    json(ex, posting);
                }
            });
            server.createContext("/internal/cv-versions/", ex -> reply(ex, 200, "application/pdf", PDF));
            server.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private static String posting(UUID id, String title, String channel, String email, String url) {
            return """
                    {"id":"%s","source":"wuzzuf","companyName":"Acme","title":"%s","applyChannel":"%s",
                     "applyEmail":%s,"applyUrl":%s,"closedAt":null}""".formatted(id, title, channel,
                    email == null ? "null" : "\"" + email + "\"", url == null ? "null" : "\"" + url + "\"");
        }

        private static void json(HttpExchange exchange, String body) throws IOException {
            reply(exchange, 200, "application/json", body.getBytes(StandardCharsets.UTF_8));
        }

        private static void reply(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTopics {

        @Bean
        NewTopic cvTopic() {
            return new NewTopic(Topics.CV, 1, (short) 1);
        }

        @Bean
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }

        @Bean
        NewTopic applicationTopic() {
            return new NewTopic(Topics.APPLICATION, 1, (short) 1);
        }
    }
}
