package com.jobradar.llmgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.llmgateway.application.UserErasureService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The gateway end to end against real Postgres and Redis, with only the offline mock provider enabled:
 * chat with ledger rows and a Redis cache hit, scripted tool calls, embeddings fitted to the requested size,
 * the user's usage report, and erasure on user deletion.
 */
@SpringBootTest(properties = {
    "jobradar.security.jwks-uri=http://localhost:1/jwks",
    "jobradar.llm.allow-mock=true",
    "spring.kafka.bootstrap-servers=localhost:1",
    "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
@Testcontainers
class LlmGatewayIT {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-0000000000aa");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    UserErasureService erasure;

    private final JsonMapper json = JsonMapper.builder().build();

    private static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("agent-service").claim("scope", "internal"))
                .authorities(new SimpleGrantedAuthority("SCOPE_internal"));
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private JsonNode postJson(String path, String body) throws Exception {
        String response = mvc.perform(post(path).with(service()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response);
    }

    @Test
    void chatEmbeddingsUsageAndErasure() throws Exception {
        String deterministic = """
                {"profile":"fast","purpose":"it","userId":"%s","temperature":0,
                 "messages":[{"role":"user","content":"What is 2 + 3?"}]}""".formatted(USER);

        JsonNode first = postJson("/v1/chat", deterministic);
        JsonNode second = postJson("/v1/chat", deterministic);

        // Every real provider is disabled without credentials, so the route falls through to the mock.
        assertThat(first.path("provider").asString()).isEqualTo("mock");
        assertThat(first.path("message").path("content").asString()).contains("5");
        assertThat(first.path("cached").asBoolean()).isFalse();
        assertThat(first.path("attempts").size()).isGreaterThan(1);
        assertThat(second.path("cached").asBoolean()).isTrue();
        assertThat(redis.keys("llm:chat:*")).isNotEmpty();

        // The scripted mock asks for a tool when the agent wants jobs found.
        JsonNode tool = postJson("/v1/chat", """
                {"profile":"smart","userId":"%s","messages":[{"role":"user","content":"Find me remote java jobs"}],
                 "tools":[{"name":"search_postings","description":"Search postings",
                           "parameters":{"type":"object","properties":{"query":{"type":"string"}}}}]}"""
                .formatted(USER));
        assertThat(tool.path("finishReason").asString()).isEqualTo("tool_calls");
        assertThat(tool.path("message").path("toolCalls").get(0).path("name").asString()).isEqualTo("search_postings");

        JsonNode embeddings = postJson("/v1/embeddings", """
                {"userId":"%s","inputs":["senior java developer","kotlin backend engineer"]}""".formatted(USER));
        assertThat(embeddings.path("dimensions").asInt()).isEqualTo(1024);
        assertThat(embeddings.path("vectors").size()).isEqualTo(2);
        assertThat(embeddings.path("vectors").get(0).size()).isEqualTo(1024);
        assertThat(postJson("/v1/embeddings", """
                {"inputs":["senior java developer"],"dimensions":1024}""").path("cached").asBoolean()).isTrue();

        long rows = jdbc.sql("select count(*) from usage_record where user_id = :u").param("u", USER)
                .query(Long.class).single();
        assertThat(rows).isGreaterThanOrEqualTo(4);

        mvc.perform(get("/v1/usage").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].provider").value("mock"))
                .andExpect(jsonPath("$.limits.userDailyCalls").value(300));

        mvc.perform(get("/v1/models").with(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routes.fast").isArray());

        UUID eventId = UUID.randomUUID();
        erasure.erase(eventId, USER);
        erasure.erase(eventId, USER);
        assertThat(jdbc.sql("select count(*) from usage_record where user_id = :u").param("u", USER)
                .query(Long.class).single()).isZero();
    }

    @Test
    void streamsFromTheMock() throws Exception {
        var result = mvc.perform(post("/v1/chat/stream").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"messages\":[{\"role\":\"user\",\"content\":\"hello there\"}]}"))
                .andExpect(status().isOk())
                .andReturn();
        long deadline = System.currentTimeMillis() + 10_000;
        String events = result.getResponse().getContentAsString();
        while (!events.contains("event:done") && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
            events = result.getResponse().getContentAsString();
        }

        assertThat(events).contains("event:token").contains("event:done").doesNotContain("event:error");
    }
}
