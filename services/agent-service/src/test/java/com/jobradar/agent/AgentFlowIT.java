package com.jobradar.agent;

import static com.jobradar.agent.testing.ScriptedLlmClient.call;
import static com.jobradar.agent.testing.ScriptedLlmClient.calls;
import static com.jobradar.agent.testing.ScriptedLlmClient.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.testing.FakeServices;
import com.jobradar.agent.testing.ScriptedLlmClient;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.client.ServiceTokenProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A copilot conversation end to end against real Postgres and Kafka: create a conversation, stream two
 * turns over SSE (tools reaching faked services with the right tokens), read the folded conversation and
 * a run trace back from the database, and erase everything on user.deleted. Only the model is scripted.
 */
@SpringBootTest(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
@AutoConfigureMockMvc
@Testcontainers
@Import(AgentFlowIT.TestBeans.class)
class AgentFlowIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static final FakeServices SERVICES = new FakeServices();
    static final ScriptedLlmClient LLM = new ScriptedLlmClient();
    static final UUID USER = UUID.randomUUID();
    static final String POSTING = "0193e0a0-0000-7000-8000-0000000000a1";
    static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        for (String client : List.of("profile", "ingestion", "matching", "tailoring", "application", "llm-gateway")) {
            registry.add("jobradar.agent.clients." + client, SERVICES::url);
        }
    }

    @AfterAll
    static void stopServices() {
        SERVICES.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @MockitoBean
    ServiceTokenProvider serviceTokens;

    @BeforeEach
    void fakes() {
        given(serviceTokens.token()).willReturn("service-token");
        SERVICES.json("GET /profiles/me", """
                {"preferences": {"roles": ["Backend Engineer"], "cities": ["Cairo"]}}""");
        SERVICES.json("GET /matches", """
                {"items": [{"postingId": "%s", "title": "Backend Intern", "companyName": "Instabug",
                            "band": "HOT", "fitScore": 88, "ageMinutes": 90}], "nextCursor": null}""".formatted(POSTING));
        SERVICES.json("POST /internal/profiles/" + USER + "/bullets/drafts", """
                [{"id": "d1", "section": "PROJECT", "group": "FitCrew", "status": "DRAFT",
                  "text": "Built a workout tracker with Spring Boot"}]""");
    }

    @Test
    void aConversationFromFirstMessageToErasure() throws Exception {
        String created = mvc.perform(post("/conversations").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\": \"DEFAULT\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("GENERAL"))
                .andReturn().getResponse().getContentAsString();
        UUID conversation = UUID.fromString(JSON.readTree(created).get("id").asString());

        // Turn 1: a tool call to matching-service, then an answer that links the posting.
        LLM.then(calls(call("c1", "list_matches", "{\"band\": \"HOT\", \"limit\": 5}")))
                .then(text("One hot match: [Backend Intern at Instabug](/postings/" + POSTING + ")."));
        List<Map.Entry<String, JsonNode>> events = stream(conversation, "Any hot backend jobs?");

        assertThat(events).extracting(Map.Entry::getKey).first().isEqualTo("tool_call");
        assertThat(events).extracting(Map.Entry::getKey).contains("tool_result", "token").last().isEqualTo("done");
        JsonNode toolResult = events.get(1).getValue();
        assertThat(toolResult.path("name").asString()).isEqualTo("list_matches");
        assertThat(toolResult.path("result").path("items").get(0).path("postingId").asString()).isEqualTo(POSTING);
        JsonNode done = events.getLast().getValue();
        assertThat(done.path("status").asString()).isEqualTo("COMPLETED");
        UUID run = UUID.fromString(done.path("runId").asString());

        // Turn 2: a draft goes to profile-service's internal API, with the service token.
        LLM.then(calls(call("c2", "draft_bullets", """
                {"bullets": [{"section": "PROJECT", "group": "FitCrew",
                              "text": "Built a workout tracker with Spring Boot"}]}""")))
                .then(text("Saved one draft bullet for you to confirm in the CV studio."));
        assertThat(stream(conversation, "Add my FitCrew project").getLast().getKey()).isEqualTo("done");

        // The model saw the first turn, its tool call and the wrapped result, as history.
        assertThat(LLM.requests.get(2).messages()).hasSize(6);
        assertThat(LLM.requests.get(2).messages().get(3).content()).startsWith("<tool_result name=\"list_matches\">");

        // User-facing calls carried the user's token; /internal/** the service token; the gateway was not called.
        assertThat(SERVICES.requestsTo("/matches")).extracting(FakeServices.Request::authorization)
                .containsOnly("Bearer token");
        assertThat(SERVICES.requestsTo("/internal/")).extracting(FakeServices.Request::authorization)
                .containsOnly("Bearer service-token");

        mvc.perform(get("/conversations/" + conversation).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Any hot backend jobs?"))
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].toolCalls[0].arguments.band").value("HOT"))
                .andExpect(jsonPath("$.messages[1].toolResults[0].result.items[0].fitScore").value(88))
                .andExpect(jsonPath("$.messages[3].toolResults[0].name").value("draft_bullets"));

        mvc.perform(get("/conversations/" + conversation + "/runs/" + run).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.promptVersion").value("agent-system.v1"))
                .andExpect(jsonPath("$.model").value("scripted-model"))
                .andExpect(jsonPath("$.inputTokens").value(200))
                .andExpect(jsonPath("$.trace.length()").value(3))
                .andExpect(jsonPath("$.trace[1].kind").value("TOOL"))
                .andExpect(jsonPath("$.trace[1].input.arguments.band").value("HOT"));

        // Another user sees nothing.
        mvc.perform(get("/conversations/" + conversation).with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/conversations").with(user()))
                .andExpect(jsonPath("$.items[0].id").value(conversation.toString()));
        mvc.perform(get("/tools").with(user()))
                .andExpect(jsonPath("$.items.length()").value(13));

        // identity-service deletes the user: everything goes, and a redelivery is harmless.
        EventEnvelope<UserDeleted> deleted = EventEnvelope.of(new UserDeleted(USER), "identity-service");
        publish(deleted);
        await().atMost(Duration.ofSeconds(30)).until(() -> count("conversation") == 0);
        publish(deleted);
        assertThat(jdbc.sql("select count(*) from message").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from agent_step").query(Long.class).single()).isZero();
        await().atMost(Duration.ofSeconds(30)).until(() ->
                jdbc.sql("select count(*) from processed_event where event_id = :id").param("id", deleted.eventId())
                        .query(Long.class).single() == 1);
    }

    private List<Map.Entry<String, JsonNode>> stream(UUID conversation, String content) throws Exception {
        MvcResult result = mvc.perform(post("/conversations/" + conversation + "/messages").with(user())
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                        .content(JSON.writeValueAsString(Map.of("content", content))))
                .andExpect(request().asyncStarted())
                .andReturn();
        result.getAsyncResult(30_000);
        List<Map.Entry<String, JsonNode>> events = new ArrayList<>();
        String event = null;
        for (String line : result.getResponse().getContentAsString().split("\n")) {
            if (line.startsWith("event:")) {
                event = line.substring(6).strip();
            } else if (line.startsWith("data:")) {
                events.add(Map.entry(event, JSON.readTree(line.substring(5).strip())));
            }
        }
        return events;
    }

    private long count(String table) {
        // Table names come from this test only.
        return jdbc.sql("select count(*) from " + table + " where user_id = :id").param("id", USER)
                .query(Long.class).single();
    }

    private static void publish(EventEnvelope<UserDeleted> envelope) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(Topics.USER, USER.toString(), JSON.writeValueAsString(envelope))).get();
        }
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        @Primary
        LlmClient scriptedLlm() {
            return LLM;
        }

        @Bean
        NewTopic userTopic() {
            return new NewTopic(Topics.USER, 1, (short) 1);
        }
    }
}
