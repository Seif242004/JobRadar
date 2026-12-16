package com.jobradar.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.notification.infra.channel.StubHttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The notification lifecycle against real Postgres and Kafka, with ntfy replaced by a local stub: default
 * preferences from user.registered, an apply-now push once the match and its tailored CV have both
 * arrived, in-app-only application updates, redelivered events ignored, the bell's read state, and
 * erasure on user.deleted. The scheduled jobs are off so the digest cannot interleave.
 */
@SpringBootTest(properties = {
        "jobradar.security.jwks-uri=http://localhost:1/jwks",
        "jobradar.notification.jobs.enabled=false",
        "jobradar.notification.ingestion-url=http://localhost:1"})
@AutoConfigureMockMvc
@Testcontainers
@Import(NotificationFlowIT.KafkaTopics.class)
class NotificationFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final StubHttpServer NTFY = stub();
    static final UUID USER = UUID.randomUUID();
    static final UUID HOT_POSTING = UUID.randomUUID();
    static final UUID WARM_POSTING = UUID.randomUUID();
    static final UUID APPLICATION = UUID.randomUUID();
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration WAIT = Duration.ofSeconds(30);

    @DynamicPropertySource
    static void ntfy(DynamicPropertyRegistry registry) {
        registry.add("jobradar.notification.ntfy.url", () -> NTFY.uri("/").toString());
    }

    @AfterAll
    static void stopStub() {
        NTFY.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void fullNotificationLifecycle() throws Exception {
        // identity-service announces the user: defaults with the account email, and an email channel left off.
        send(new UserRegistered(USER, "sara@example.com", "Sara"));
        await().atMost(WAIT).until(() -> count("notification_preference") == 1);
        mvc.perform(get("/notifications/preferences").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timezone").value("Africa/Cairo"))
                .andExpect(jsonPath("$.applyNowMinFit").value(85))
                .andExpect(jsonPath("$.email").value("sara@example.com"));
        mvc.perform(get("/channels").with(user()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].kind").value("EMAIL"))
                .andExpect(jsonPath("$[0].enabled").value(false));

        // No quiet hours, so the test does not depend on the time of day; then an ntfy topic.
        mvc.perform(put("/notifications/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quietHours\": null, \"timezone\": \"Africa/Cairo\", \"applyNowMinFit\": 85}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quietHours").doesNotExist());
        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"NTFY\", \"target\": \"sara-jobs-7f3a\"}"))
                .andExpect(status().isCreated());

        // The tailored CV arrives first, then the strong fresh match: one apply-now push, on ntfy, urgent.
        send(new CvTailored(USER, HOT_POSTING, UUID.randomUUID(), 87.0, "cv/hot.pdf"));
        EventEnvelope<MatchScored> hot = EventEnvelope.of(
                new MatchScored(USER, HOT_POSTING, true, 92.0, 0.9, Band.HOT, 0.95, "strong match", 5), "matching-service");
        send(hot);
        await().atMost(WAIT).until(() -> NTFY.requests().size() == 1);
        JsonNode push = JSON.readTree(NTFY.only().bodyText());
        assertThat(push.path("topic").asString()).isEqualTo("sara-jobs-7f3a");
        assertThat(push.path("title").asString()).startsWith("Apply now: ");
        assertThat(push.path("priority").asInt()).isEqualTo(5);
        assertThat(push.path("click").asString()).isEqualTo("http://localhost:5173/postings/" + HOT_POSTING);
        await().atMost(WAIT).until(() -> deliveries("SENT") == 1);

        // Kafka redelivers the match: nothing new.
        send(hot);
        // A warm match waits for the three-hourly batch instead of pushing.
        send(new MatchScored(USER, WARM_POSTING, true, 74.0, 0.6, Band.WARM, 0.5, "good match", 30));
        await().atMost(WAIT).until(() -> count("pending_batch") == 1);

        // Application lifecycle steps the user did not take are in-app only.
        send(new ApplicationProposed(USER, APPLICATION, HOT_POSTING, ApplyChannel.EMAIL));
        send(new ApplicationStatusChanged(USER, APPLICATION, HOT_POSTING, ApplicationStatus.SENT,
                ApplicationStatus.INTERVIEW));
        await().atMost(WAIT).until(() -> count("notification") == 3);
        assertThat(NTFY.requests()).hasSize(1);
        assertThat(count("delivery")).isEqualTo(1);

        mvc.perform(get("/notifications").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].kind").value("REPLY"))
                .andExpect(jsonPath("$.items[2].kind").value("APPLY_NOW"))
                .andExpect(jsonPath("$.unreadCount").value(3));
        mvc.perform(post("/notifications/read-all").with(user())).andExpect(status().isNoContent());
        mvc.perform(get("/notifications/unread-count").with(user())).andExpect(jsonPath("$.count").value(0));

        // Account deleted: every row of the user goes.
        send(new UserDeleted(USER));
        await().atMost(WAIT).until(() -> count("notification_preference") == 0);
        for (String table : List.of("notification", "delivery", "channel_subscription", "alert_candidate",
                "pending_batch", "application_view")) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private long count(String table) {
        // Table names come from this test only.
        return jdbc.sql("select count(*) from " + table + " where user_id = :id").param("id", USER)
                .query(Long.class).single();
    }

    private long deliveries(String status) {
        return jdbc.sql("select count(*) from delivery where user_id = :id and status = :status")
                .param("id", USER).param("status", status).query(Long.class).single();
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("email", "sara@example.com")
                .claim("roles", List.of("USER")));
    }

    private static void send(DomainEvent event) throws Exception {
        send(EventEnvelope.of(event, "test"));
    }

    private static void send(EventEnvelope<? extends DomainEvent> envelope) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(envelope.data().topic(), envelope.data().key(),
                    JSON.writeValueAsString(envelope))).get();
        }
    }

    private static StubHttpServer stub() {
        try {
            return new StubHttpServer();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTopics {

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

        @Bean
        NewTopic applicationTopic() {
            return new NewTopic(Topics.APPLICATION, 1, (short) 1);
        }
    }
}
