package com.jobradar.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.Topics;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole identity flow against real Postgres and Kafka: bootstrap admin, invite, register, refresh
 * rotation with reuse detection, service tokens, brute-force lockout, deletion, and the outbox events.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "jobradar.identity.password-hash-strength=4",
    "jobradar.identity.bootstrap-admin.email=admin@jobradar.test",
    "jobradar.identity.bootstrap-admin.password=bootstrap admin password",
    "jobradar.identity.keys.encryption-secret=integration-test-key-encryption-secret",
    "jobradar.identity.service-clients[0].id=matching-service",
    "jobradar.identity.service-clients[0].secret=matching-secret",
    "jobradar.identity.service-clients[1].id=unused",
    "jobradar.security.issuer=https://jobradar.test"
})
@Testcontainers
class IdentityFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.0"));

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void fullAccountLifecycle() {
        // The bootstrap admin exists and can log in.
        Response adminLogin = post("/auth/login", null, Map.of("email", "admin@jobradar.test",
                "password", "bootstrap admin password"));
        assertThat(adminLogin.status()).isEqualTo(200);
        String adminToken = adminLogin.string("accessToken");

        // JWKS lists the active key.
        Response jwks = get("/.well-known/jwks.json", null);
        assertThat(jwks.status()).isEqualTo(200);
        assertThat(jwks.body().get("keys").toString()).contains("ES256");

        // The admin issues an invite; a user registers with it.
        Response invite = post("/invites", adminToken, Map.of("email", "seif@jobradar.test"));
        assertThat(invite.status()).isEqualTo(201);
        Response registered = post("/auth/register", null, Map.of("inviteCode", invite.string("code"),
                "email", "Seif@JobRadar.test", "password", "correct horse battery", "displayName", "Seif"));
        assertThat(registered.status()).isEqualTo(201);
        assertThat(post("/auth/register", null, Map.of("inviteCode", invite.string("code"),
                "email", "seif@jobradar.test", "password", "correct horse battery", "displayName", "Again"))
                .string("type")).endsWith("/invalid-invite");

        // identity verifies its own tokens locally.
        Response me = get("/users/me", registered.string("accessToken"));
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.string("email")).isEqualTo("seif@jobradar.test");
        UUID userId = UUID.fromString(me.string("id"));

        // The admin's pages count and list people; anyone else is refused.
        Response overview = get("/admin/overview", adminToken);
        assertThat(overview.status()).isEqualTo(200);
        assertThat(overview.body().get("people").toString()).isEqualTo("2");
        assertThat(overview.body().get("seenThisWeek").toString()).isEqualTo("2");
        assertThat(Long.parseLong(overview.body().get("databaseBytes").toString())).isPositive();
        assertThat(get("/admin/people?q=SEIF", adminToken).body().get("items").toString())
                .contains("seif@jobradar.test", "lastSeenAt").doesNotContain("admin@jobradar.test", "password");
        assertThat(get("/admin/people", registered.string("accessToken")).status()).isEqualTo(403);

        // Refresh rotation and reuse detection.
        String first = registered.string("refreshToken");
        Response rotated = post("/auth/refresh", null, Map.of("refreshToken", first));
        assertThat(rotated.status()).isEqualTo(200);
        Response replay = post("/auth/refresh", null, Map.of("refreshToken", first));
        assertThat(replay.status()).isEqualTo(401);
        assertThat(replay.string("type")).endsWith("/refresh-token-reused");
        assertThat(post("/auth/refresh", null, Map.of("refreshToken", rotated.string("refreshToken"))).status())
                .isEqualTo(401);
        assertThat(jdbc.sql("select count(*) from refresh_token where user_id = :id and revoked_at is null")
                .param("id", userId).query(Long.class).single()).isZero();

        // Renaming.
        Response renamed = request("PATCH", "/users/me", rotated.string("accessToken"), Map.of("displayName", "Seif T"));
        assertThat(renamed.string("displayName")).isEqualTo("Seif T");

        // Deletion: 204, then the account is gone and its email can no longer log in.
        String session = post("/auth/login", null, Map.of("email", "seif@jobradar.test",
                "password", "correct horse battery")).string("accessToken");
        assertThat(request("DELETE", "/users/me", session, null).status()).isEqualTo(204);
        assertThat(get("/users/me", session).status()).isEqualTo(404);
        assertThat(post("/auth/login", null, Map.of("email", "seif@jobradar.test",
                "password", "correct horse battery")).status()).isEqualTo(401);

        // Both events left through the outbox, wrapped in envelopes and keyed by the user id.
        List<ConsumerRecord<String, String>> events = consumeUserEvents(userId.toString(), 2);
        assertThat(events).extracting(ConsumerRecord::value)
                .anySatisfy(v -> assertThat(read(v.getBytes(StandardCharsets.UTF_8)))
                        .containsEntry("type", "user.registered")
                        .containsEntry("source", "identity-service")
                        .containsEntry("data", Map.of("userId", userId.toString(), "email", "seif@jobradar.test",
                                "displayName", "Seif")))
                .anySatisfy(v -> assertThat(read(v.getBytes(StandardCharsets.UTF_8)))
                        .containsEntry("type", "user.deleted")
                        .containsEntry("data", Map.of("userId", userId.toString())));
    }

    @Test
    void serviceTokensAreForInternalCallsOnly() {
        String basic = Base64.getEncoder().encodeToString("matching-service:matching-secret".getBytes(StandardCharsets.UTF_8));
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", "internal");
        Response token = RestClient.create().post().uri(url("/oauth2/token"))
                .header(HttpHeaders.AUTHORIZATION, "Basic " + basic)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange((req, res) -> new Response(res.getStatusCode().value(), read(res.getBody().readAllBytes())));
        assertThat(token.status()).isEqualTo(200);
        assertThat(token.string("scope")).isEqualTo("internal");

        // A service token is not a user.
        assertThat(get("/users/me", token.string("access_token")).status()).isEqualTo(401);
    }

    @Test
    void repeatedFailuresLockTheAddress() {
        // An address that does not exist locks the same way, so lockouts do not reveal which accounts exist.
        for (int i = 0; i < 5; i++) {
            assertThat(post("/auth/login", null, Map.of("email", "ghost@jobradar.test", "password", "wrong password " + i))
                    .status()).isEqualTo(401);
        }
        Response locked = post("/auth/login", null, Map.of("email", "ghost@jobradar.test",
                "password", "any password at all"));
        assertThat(locked.status()).isEqualTo(429);
        assertThat(locked.string("type")).endsWith("/too-many-login-attempts");
    }

    private List<ConsumerRecord<String, String>> consumeUserEvents(String key, int expected) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "identity-it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(Topics.USER));
            Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
            while (found.size() < expected && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> {
                    if (key.equals(record.key())) {
                        found.add(record);
                    }
                });
            }
        }
        return found;
    }

    // --- tiny HTTP helpers ---------------------------------------------------------------------

    private record Response(int status, Map<String, Object> body) {
        String string(String field) {
            Object value = body.get(field);
            return value == null ? null : value.toString();
        }
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private Response get(String path, String token) {
        return request("GET", path, token, null);
    }

    private Response post(String path, String token, Object body) {
        return request("POST", path, token, body);
    }

    private Response request(String method, String path, String token, Object body) {
        var spec = RestClient.create().method(org.springframework.http.HttpMethod.valueOf(method)).uri(url(path));
        if (token != null) {
            spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return spec.exchange((req, res) -> new Response(res.getStatusCode().value(), read(res.getBody().readAllBytes())));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(byte[] bytes) {
        if (bytes.length == 0) {
            return Map.of();
        }
        return json.readValue(bytes, Map.class);
    }
}
