package com.jobradar.tailoring.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.tailoring.application.port.ChatGateway.Message;
import com.jobradar.tailoring.application.port.ChatGateway.Prompt;
import com.jobradar.tailoring.application.port.ChatGateway.Reply;
import com.jobradar.tailoring.application.port.DownstreamException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class LlmGatewayClientTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://llm-gateway");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final LlmGatewayClient client = new LlmGatewayClient(builder.build(), "smart");
    private final Prompt prompt = new Prompt(UUID.randomUUID(), "tailor",
            List.of(Message.system("s"), Message.user("u")), "cv_selection", Map.of("type", "object"), 600);

    @Test
    void sendsTheSmartProfileTheSchemaAndZeroTemperature() {
        server.expect(requestTo("http://llm-gateway/v1/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.profile").value("smart"))
                .andExpect(jsonPath("$.purpose").value("tailor"))
                .andExpect(jsonPath("$.userId").value(prompt.userId().toString()))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.maxTokens").value(600))
                .andExpect(jsonPath("$.responseFormat.type").value("json_schema"))
                .andExpect(jsonPath("$.responseFormat.name").value("cv_selection"))
                .andExpect(jsonPath("$.responseFormat.schema.type").value("object"))
                .andExpect(jsonPath("$.messages[1].content").value("u"))
                .andRespond(withSuccess("""
                        {"id":"c1","provider":"local","model":"qwen","finishReason":"stop",
                         "message":{"role":"assistant","content":"{\\"bulletIds\\":[]}"}}""",
                        MediaType.APPLICATION_JSON));

        Reply reply = client.complete(prompt);

        assertThat(reply.model()).isEqualTo("qwen");
        assertThat(reply.content()).isEqualTo("{\"bulletIds\":[]}");
        server.verify();
    }

    @Test
    void aSpentBudgetIsReportedAsSuch() {
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> client.complete(prompt)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.BUDGET_EXHAUSTED));
    }

    @Test
    void aGatewayWithNoKeyIsToldApartFromOneWhoseModelsFailed() {
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"type\":\"https://jobradar.dev/problems/no-model-set-up\"}"));
        assertThatThrownBy(() -> client.complete(prompt)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.NOT_SET_UP));
        server.reset();
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client.complete(prompt)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.UNAVAILABLE));
    }

    @Test
    void theMockStandingInForAModelThatFailedIsAFailureNotAMissingModel() {
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withSuccess(mock("""
                {"provider":"nvidia","outcome":"timeout","latencyMs":25000},"""), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.complete(prompt)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.UNAVAILABLE));
        server.reset();
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withSuccess(mock("""
                {"provider":"nvidia","outcome":"skipped","reason":"disabled","latencyMs":0},"""), MediaType.APPLICATION_JSON));
        assertThat(client.complete(prompt).fromMock()).isTrue();
    }

    private static String mock(String attempts) {
        return """
                {"provider":"mock","model":"echo","message":{"role":"assistant","content":"{}"},
                 "attempts":[%s{"provider":"mock","outcome":"ok","latencyMs":1}]}""".formatted(attempts);
    }

    @Test
    void aResponseWithoutAMessageIsAnError() {
        server.expect(requestTo("http://llm-gateway/v1/chat"))
                .andRespond(withSuccess("{\"model\":\"qwen\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.complete(prompt)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.ERROR));
    }
}
