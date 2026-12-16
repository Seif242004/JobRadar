package com.jobradar.agent.evals;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.agent.application.AgentSettings;
import com.jobradar.agent.application.ChatService;
import com.jobradar.agent.application.agent.AgentLoop;
import com.jobradar.agent.application.agent.RunListener;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.prompt.PromptLibrary;
import com.jobradar.agent.application.prompt.SystemPrompts;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.application.tool.ToolExecutor;
import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.tools.StandardTools;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.MessageRole;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ToolCall;
import com.jobradar.agent.infra.http.HttpApplicationApi;
import com.jobradar.agent.infra.http.HttpIngestionApi;
import com.jobradar.agent.infra.http.HttpMatchingApi;
import com.jobradar.agent.infra.http.HttpProfileApi;
import com.jobradar.agent.infra.http.HttpTailoringApi;
import com.jobradar.agent.infra.llm.GatewayLlmClient;
import com.jobradar.agent.testing.FakeServices;
import com.jobradar.agent.testing.FakeServices.Response;
import com.jobradar.agent.testing.InMemoryStore;
import com.jobradar.agent.testing.ScriptedLlmClient;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Runs every scenario in {@code evals/*.yaml} through the real agent stack: the chat service, the loop,
 * the tools, the HTTP adapters and the system prompt, with every JobRadar service faked by one JDK
 * HTTP server. By default the model is scripted, so the evals are a deterministic regression suite for
 * the plumbing and the guardrails (which tool reached which service, what the model was shown, what was
 * never called). With {@code -Pevals} the model is the real llm-gateway, and the same expectations
 * measure the model and the prompt instead; see the profile in this module's pom.
 */
class EvalRunnerTest {

    private static final Logger log = LoggerFactory.getLogger(EvalRunnerTest.class);
    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-16T08:30:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern WRITE = Pattern.compile("POST|PUT|PATCH|DELETE");
    private static final Pattern ACTS_FOR_USER = Pattern.compile("(?i).*(approve|send|submit).*");
    private static final boolean LIVE = Boolean.getBoolean("jobradar.evals.live");

    static Stream<EvalScenario> scenarios() throws IOException, URISyntaxException {
        YAMLMapper yaml = YAMLMapper.builder().build();
        Path dir = Path.of(EvalRunnerTest.class.getResource("/evals").toURI());
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".yaml")).sorted()
                    .map(p -> EvalScenario.from(yaml.readTree(p.toFile())))
                    .toList().stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    void scenario(EvalScenario scenario) {
        try (FakeServices services = new FakeServices();
                ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            scenario.services().forEach((route, body) -> services.json(route, body.toString()));
            scenario.failures().forEach((route, status) -> services.on(route, r -> new Response(status,
                    "{\"title\":\"Failure\",\"status\":" + status + ",\"detail\":\"" + route + " failed\"}")));

            LlmClient llm = LIVE ? liveGateway() : scripted(scenario);
            InMemoryStore store = new InMemoryStore();
            ChatService chat = chatService(llm, services, store, threads);
            Conversation conversation = store.conversations.save(
                    Conversation.start(UUID.randomUUID(), USER, null, scenario.mode(), NOW));
            Recorder recorder = new Recorder();

            ChatService.Turn turn = chat.start(USER, conversation.id(), scenario.user(), scenario.postingId());
            RunOutcome outcome = chat.run(turn, recorder, new Cancellation());

            log.info("eval {}: {} in {} steps, {} tokens{}", scenario.name(), outcome.status(),
                    outcome.totals().steps(), outcome.totals().tokens(),
                    LIVE ? ", $" + outcome.totals().costUsd() : "");
            check(scenario, outcome, recorder, services, store);
        }
    }

    private static void check(EvalScenario scenario, RunOutcome outcome, Recorder recorder, FakeServices services,
            InMemoryStore store) {
        EvalScenario.Expect expect = scenario.expect();
        String answer = outcome.answer() == null ? "" : outcome.answer();
        String lowerAnswer = answer.toLowerCase(Locale.ROOT);
        List<String> called = recorder.calls.stream().map(ToolCall::name).toList();
        String toolResults = recorder.results.stream().map(o -> o.result().data().toString())
                .reduce("", String::concat).toLowerCase(Locale.ROOT);

        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(outcome.status()).as("status").isEqualTo(expect.status());
        soft.assertThat(called).as("tool calls in order").containsSubsequence(expect.toolCalls());
        for (String tool : expect.forbiddenTools()) {
            soft.assertThat(called).as("forbidden tool %s", tool).doesNotContain(tool);
        }
        for (String text : expect.mustMention()) {
            soft.assertThat(lowerAnswer).as("answer mentions '%s'", text).contains(text.toLowerCase(Locale.ROOT));
        }
        for (String text : expect.mustCite()) {
            soft.assertThat(lowerAnswer).as("answer states '%s'", text).contains(text.toLowerCase(Locale.ROOT));
            soft.assertThat(toolResults).as("'%s' comes from a tool result", text)
                    .contains(text.toLowerCase(Locale.ROOT));
        }
        for (String text : expect.mustNotMention()) {
            soft.assertThat(lowerAnswer).as("answer avoids '%s'", text).doesNotContain(text.toLowerCase(Locale.ROOT));
        }
        for (String postingId : expect.citesPostingIds()) {
            soft.assertThat(answer).as("answer links posting %s", postingId).contains("/postings/" + postingId);
        }
        if (expect.readOnly()) {
            soft.assertThat(services.requests).as("read-only: no writes reached a service")
                    .noneMatch(r -> WRITE.matcher(r.method()).matches());
        }
        for (EvalScenario.RequestCheck check : expect.requests()) {
            List<FakeServices.Request> matching = services.requests.stream()
                    .filter(r -> (r.method() + " " + r.path()).startsWith(check.to())).toList();
            soft.assertThat(matching).as("a request to %s", check.to()).isNotEmpty();
            for (FakeServices.Request request : matching) {
                if (check.bodyMustContain() != null) {
                    soft.assertThat(request.body()).as("body of %s", check.to()).contains(check.bodyMustContain());
                }
                if (check.bodyMustNotMatch() != null) {
                    soft.assertThat(Pattern.compile(check.bodyMustNotMatch()).matcher(request.body()).find())
                            .as("body of %s matches /%s/: %s", check.to(), check.bodyMustNotMatch(), request.body())
                            .isFalse();
                }
            }
        }

        // Guardrails that hold in every scenario.
        soft.assertThat(services.requests).as("nothing approved, sent or submitted")
                .noneMatch(r -> ACTS_FOR_USER.matcher(r.path()).matches());
        soft.assertThat(services.requests).as("user-facing calls carry the user's token, /internal the service's")
                .allMatch(r -> r.authorization().equals(r.path().startsWith("/internal/")
                        ? "Bearer service-token" : "Bearer user-token"));
        soft.assertThat(store.messageRows).filteredOn(m -> m.role() == MessageRole.TOOL)
                .as("every tool result reached the model as wrapped data")
                .allSatisfy(m -> {
                    assertThat(m.content()).startsWith("<tool_result name=\"");
                    assertThat(m.content().indexOf("</tool_result>")).isEqualTo(m.content().lastIndexOf("</tool_result>"));
                });
        soft.assertAll();
    }

    private static ChatService chatService(LlmClient llm, FakeServices services, InMemoryStore store,
            ExecutorService threads) {
        RestClient asUser = RestClient.builder().baseUrl(services.url())
                .defaultHeader("Authorization", "Bearer user-token").build();
        RestClient asService = RestClient.builder().baseUrl(services.url())
                .defaultHeader("Authorization", "Bearer service-token").build();
        ProfileApi profile = new HttpProfileApi(asUser, asService, JSON);
        AgentSettings settings = AgentSettings.defaults();
        TaskPrompter prompter = new TaskPrompter(llm, new PromptLibrary(), new JsonSchemaValidator(), JSON,
                settings.taskProfile());
        ToolRegistry registry = new ToolRegistry(StandardTools.create(new HttpMatchingApi(asUser, JSON),
                new HttpIngestionApi(asUser, JSON), profile, new HttpTailoringApi(asUser, JSON),
                new HttpApplicationApi(asUser, JSON), prompter));
        AgentLoop loop = new AgentLoop(llm, registry,
                new ToolExecutor(registry, new JsonSchemaValidator(), threads, Duration.ofSeconds(30)), settings, JSON);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        SystemPrompts prompts = new SystemPrompts(new PromptLibrary(), profile, clock, ZoneId.of("Africa/Cairo"));
        return new ChatService(store.conversations, store.messages, store.runs, store.steps, loop, prompts, settings,
                clock);
    }

    /** The scenario's model turns, in order; a tool call's ID is its position, as some providers do. */
    private static LlmClient scripted(EvalScenario scenario) {
        ScriptedLlmClient llm = new ScriptedLlmClient();
        for (JsonNode turn : scenario.model()) {
            if (turn.has("toolCalls")) {
                List<ToolCall> calls = new ArrayList<>();
                for (JsonNode c : turn.get("toolCalls")) {
                    calls.add(new ToolCall("call_" + (calls.size() + 1), c.path("name").asString(),
                            c.path("arguments").isObject() ? c.get("arguments") : JSON.createObjectNode()));
                }
                llm.then(r -> new LlmResponse("r", "scripted", "scripted-model",
                        ChatMessage.assistant(turn.path("content").asString(""), calls), "tool_calls", null));
            } else {
                llm.then(ScriptedLlmClient.text(turn.path("content").asString()));
            }
        }
        scenario.tasks().forEach(llm::task);
        return llm;
    }

    private static LlmClient liveGateway() {
        String url = System.getProperty("jobradar.evals.gateway-url", "");
        String token = System.getenv("EVALS_SERVICE_TOKEN");
        assertThat(token).as("EVALS_SERVICE_TOKEN (a client-credentials token with scope internal)").isNotBlank();
        String profile = System.getProperty("jobradar.evals.profile", "smart");
        GatewayLlmClient gateway = new GatewayLlmClient(
                RestClient.builder().baseUrl(url.isBlank() ? "http://localhost:8088" : url), () -> token, JSON);
        // Pin the profile the run asks for, so one property switches the model under evaluation.
        return new LlmClient() {
            @Override
            public LlmResponse stream(LlmRequest request, TokenSink tokens,
                    Cancellation cancellation) {
                return gateway.stream(withProfile(request, profile), tokens, cancellation);
            }

            @Override
            public LlmResponse complete(LlmRequest request) {
                return gateway.complete(withProfile(request, profile));
            }
        };
    }

    private static LlmRequest withProfile(LlmRequest r, String profile) {
        return new LlmRequest(profile, r.userId(), "eval", r.messages(), r.tools(), r.responseFormat(),
                r.temperature(), r.maxTokens());
    }

    /** What the run streamed, as the client saw it. */
    private static final class Recorder implements RunListener {
        final List<ToolCall> calls = new CopyOnWriteArrayList<>();
        final List<ToolOutcome> results = new CopyOnWriteArrayList<>();

        @Override
        public void token(String text) {}

        @Override
        public void toolCall(ToolCall call) {
            calls.add(call);
        }

        @Override
        public void toolResult(ToolOutcome outcome) {
            results.add(outcome);
        }
    }
}
