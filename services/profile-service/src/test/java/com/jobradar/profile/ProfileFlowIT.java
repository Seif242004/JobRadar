package com.jobradar.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.profile.infra.pdf.CvPdfFixture;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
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
import org.springframework.mock.web.MockMultipartFile;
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
 * The whole profile lifecycle against real Postgres and Kafka: provisioning from user.registered,
 * seed and PDF imports, drafts, base CVs, tracks, agent suggestions with the no-invention check,
 * onboarding, the outbox's profile.changed events, and erasure on user.deleted.
 */
@SpringBootTest(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
@AutoConfigureMockMvc
@Testcontainers
@Import(ProfileFlowIT.KafkaTopics.class)
class ProfileFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final UUID USER = UUID.randomUUID();
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void fullProfileLifecycle() throws Exception {
        try (KafkaConsumer<String, String> changes = consumer()) {
            changes.subscribe(List.of(Topics.PROFILE));

            // identity-service announces the user: an empty profile with defaults appears, header pre-filled.
            send(new UserRegistered(USER, "omar@example.com", "Omar Hassan"));
            await().atMost(Duration.ofSeconds(30)).until(() -> count("profile") == 1);
            mvc.perform(get("/profiles/me").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.header.fullName").value("Omar Hassan"))
                    .andExpect(jsonPath("$.preferences.maxPostingAgeDays").value(21))
                    .andExpect(jsonPath("$.preferences.timezone").value("Africa/Cairo"))
                    .andExpect(jsonPath("$.preferences.fields").isEmpty())
                    .andExpect(jsonPath("$.preferences.dailyApplicationCap").value(10));

            // The v1 seed imports once; the same file again changes nothing.
            byte[] seed = resource("/seed/profile.example.json");
            mvc.perform(post("/profiles/me/import").with(user()).contentType(MediaType.APPLICATION_JSON).content(seed))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.applied").value(true))
                    .andExpect(jsonPath("$.bulletsCreated").value(2));
            mvc.perform(post("/profiles/me/import").with(user()).contentType(MediaType.APPLICATION_JSON).content(seed))
                    .andExpect(jsonPath("$.applied").value(false));

            // A CV PDF becomes drafts, invisible to other services until confirmed.
            String upload = mvc.perform(multipart("/profiles/me/import/cv-pdf").file(new MockMultipartFile("file",
                            "cv.pdf", MediaType.APPLICATION_PDF_VALUE, CvPdfFixture.sampleCv())).with(user()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.drafts[0].status").value("DRAFT"))
                    .andReturn().getResponse().getContentAsString();
            List<String> draftIds = new ArrayList<>();
            JSON.readTree(upload).get("drafts").forEach(d -> draftIds.add(d.get("id").asString()));
            assertThat(draftIds).hasSizeGreaterThanOrEqualTo(5);
            assertThat(activeBulletsSeenByServices()).hasSize(2);

            mvc.perform(post("/profiles/me/bullets/confirm").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Map.of("ids", draftIds))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(draftIds.size()));
            List<JsonNode> active = activeBulletsSeenByServices();
            assertThat(active).hasSize(2 + draftIds.size());
            String seedBullet = active.stream()
                    .filter(b -> b.get("text").asString().startsWith("Built 15+ REST services"))
                    .findFirst().orElseThrow().get("id").asString();

            // A base CV and a track built on it.
            String baseCv = body(mvc.perform(post("/profiles/me/base-cvs").with(user())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"Backend\", \"bulletIds\": [\"" + seedBullet + "\"]}"))
                    .andExpect(status().isCreated())).get("id").asString();
            mvc.perform(post("/profiles/me/tracks").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"Backend\", \"roles\": [\"Backend Engineer\"], \"baseCvId\": \""
                                    + baseCv + "\"}"))
                    .andExpect(status().isCreated());
            mvc.perform(post("/profiles/me/tracks").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"backend\"}"))
                    .andExpect(status().isConflict());

            // The agent proposes; an invented skill is flagged and needs the user's acknowledgement.
            String suggestion = body(mvc.perform(post("/internal/profiles/{userId}/suggestions", USER).with(service())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\": [{\"bulletId\": \"" + seedBullet
                                    + "\", \"proposedText\": \"Built 15+ REST services with Spring Boot, PostgreSQL and Kubernetes.\"}]}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$[0].flags[0]").value("NEW_SKILL"))).get(0).get("id").asString();
            mvc.perform(post("/profiles/me/suggestions/{id}/accept", suggestion).with(user()))
                    .andExpect(status().isConflict());
            mvc.perform(post("/profiles/me/suggestions/{id}/accept", suggestion).with(user())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"acknowledgeFlags\": true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.bullet.text").value(
                            "Built 15+ REST services with Spring Boot, PostgreSQL and Kubernetes."));

            // Every step is done, so onboarding completes.
            mvc.perform(post("/profiles/me/onboarding/complete").with(user()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.completed").value(true));
            mvc.perform(put("/profiles/me/preferences").with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"roles\": [\"Backend Engineer\"], \"dailyApplicationCap\": 4,"
                                    + " \"fields\": [\"MECHATRONICS\", \"FINANCE\"]}"))
                    .andExpect(jsonPath("$.fields[0]").value("FINANCE"))
                    .andExpect(jsonPath("$.fields[1]").value("MECHATRONICS"))
                    .andExpect(jsonPath("$.dailyApplicationCap").value(4))
                    .andExpect(jsonPath("$.aiConsent").value(false))
                    .andExpect(jsonPath("$.onboardingCompletedAt").isNotEmpty());
            mvc.perform(patch("/profiles/me/preferences").with(user()).contentType("application/merge-patch+json")
                            .content("{\"aiConsent\": true}"))
                    .andExpect(jsonPath("$.aiConsent").value(true))
                    .andExpect(jsonPath("$.dailyApplicationCap").value(4));

            // The outbox delivered profile.changed events for this user, one per committed change.
            List<JsonNode> received = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                changes.poll(Duration.ofMillis(500)).forEach(r -> received.add(JSON.readTree(r.value())));
                return received.stream().anyMatch(e -> sections(e).contains("BASE_CVS"))
                        && received.stream().anyMatch(e -> sections(e).contains("PREFERENCES"));
            });
            assertThat(received).allSatisfy(e -> {
                assertThat(e.get("type").asString()).isEqualTo(ProfileChanged.TYPE);
                assertThat(e.get("source").asString()).isEqualTo("profile-service");
                assertThat(e.get("data").get("userId").asString()).isEqualTo(USER.toString());
            });
            assertThat(received).anyMatch(e -> sections(e).contains("BULLETS"));
            assertThat(received).anyMatch(e -> sections(e).contains("HEADER"));

            // Leaving erases every row.
            send(new UserDeleted(USER));
            await().atMost(Duration.ofSeconds(30)).until(() -> count("profile") == 0);
            assertThat(count("bullet")).isZero();
            assertThat(count("base_cv")).isZero();
            assertThat(count("track")).isZero();
            assertThat(count("bullet_suggestion")).isZero();
        }
    }

    private List<JsonNode> activeBulletsSeenByServices() throws Exception {
        JsonNode profile = body(mvc.perform(get("/internal/profiles/{userId}", USER).with(service()))
                .andExpect(status().isOk()));
        List<JsonNode> bullets = new ArrayList<>();
        profile.get("bullets").forEach(bullets::add);
        assertThat(bullets).allSatisfy(b -> assertThat(b.get("status").asString()).isEqualTo("ACTIVE"));
        return bullets;
    }

    private static List<String> sections(JsonNode event) {
        List<String> out = new ArrayList<>();
        event.path("data").path("changed").forEach(s -> out.add(s.asString()));
        return out;
    }

    private long count(String table) {
        // Table names come from this test only.
        return jdbc.sql("select count(*) from " + table + " where user_id = :id").param("id", USER)
                .query(Long.class).single();
    }

    private static JsonNode body(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static byte[] resource(String path) throws Exception {
        try (InputStream in = ProfileFlowIT.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    private static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("agent-service").claim("scope", "internal"));
    }

    private static void send(DomainEvent event) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(event.topic(), event.key(),
                    JSON.writeValueAsString(EventEnvelope.of(event, "identity-service")))).get();
        }
    }

    private static KafkaConsumer<String, String> consumer() {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "profile-flow-it",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTopics {

        @Bean
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }

        @Bean
        NewTopic profileTopic() {
            return new NewTopic(Topics.PROFILE, 1, (short) 1);
        }
    }
}
