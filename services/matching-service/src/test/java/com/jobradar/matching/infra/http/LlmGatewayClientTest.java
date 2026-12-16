package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.matching.application.port.ChatGateway.Message;
import com.jobradar.matching.application.port.ChatGateway.Prompt;
import com.jobradar.matching.application.port.DownstreamException;
import java.util.Collections;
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
    private final LlmGatewayClient client = new LlmGatewayClient(builder.build(), "fast");
    private final UUID userId = UUID.randomUUID();

    @Test
    void embeddingsAskFor1024DimensionsUnderTheEmbeddingProfile() {
        server.expect(requestTo("http://llm-gateway/v1/embeddings"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.profile").value("embedding"))
                .andExpect(jsonPath("$.purpose").value("embed"))
                .andExpect(jsonPath("$.dimensions").value(1024))
                .andExpect(jsonPath("$.inputs[0]").value("Backend Intern"))
                .andRespond(withSuccess("{\"provider\":\"local\",\"model\":\"bge-m3\",\"dimensions\":1024,\"vectors\":["
                        + vector(1024) + "]}", MediaType.APPLICATION_JSON));

        var embeddings = client.embed(List.of("Backend Intern"), userId);

        assertThat(embeddings.model()).isEqualTo("bge-m3");
        assertThat(embeddings.vectors()).singleElement().satisfies(v -> assertThat(v).hasSize(1024));
        server.verify();
    }

    @Test
    void aVectorOfTheWrongSizeIsAnErrorNotAFailedInsertLater() {
        server.expect(requestTo("http://llm-gateway/v1/embeddings"))
                .andRespond(withSuccess("{\"model\":\"m\",\"vectors\":[" + vector(768) + "]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.embed(List.of("x"), userId))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.reason()).isEqualTo("error"));
    }

    @Test
    void aSpentBudgetIsReportedAsSuch() {
        server.expect(requestTo("http://llm-gateway/v1/embeddings")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client.embed(List.of("x"), userId))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.tag()).isEqualTo("llm-gateway:budget-exhausted"));
    }

    @Test
    void chatSendsTheSchemaTheProfileAndZeroTemperature() {
        server.expect(requestTo("http://llm-gateway/v1/chat"))
                .andExpect(jsonPath("$.profile").value("fast"))
                .andExpect(jsonPath("$.purpose").value("match-rerank"))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.responseFormat.type").value("json_schema"))
                .andExpect(jsonPath("$.responseFormat.name").value("match_fit"))
                .andExpect(jsonPath("$.messages[1].role").value("user"))
                .andRespond(withSuccess("{\"provider\":\"groq\",\"model\":\"llama\",\"message\":{\"role\":\"assistant\","
                        + "\"content\":\"{\\\"fit\\\":80,\\\"reason\\\":\\\"ok\\\"}\"}}", MediaType.APPLICATION_JSON));

        var reply = client.complete(new Prompt(userId, "match-rerank",
                List.of(new Message("system", "s"), new Message("user", "u")), "match_fit",
                Map.of("type", "object"), 200));

        assertThat(reply.content()).isEqualTo("{\"fit\":80,\"reason\":\"ok\"}");
        assertThat(reply.model()).isEqualTo("llama");
        assertThat(reply.provider()).isEqualTo("groq");
        assertThat(reply.fromMock()).isFalse();
    }

    @Test
    void anUnavailableGatewayIsUnavailable() {
        server.expect(requestTo("http://llm-gateway/v1/chat")).andRespond(withServiceUnavailable());

        assertThatThrownBy(() -> client.complete(new Prompt(userId, "p", List.of(), "s", Map.of(), 10)))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.reason()).isEqualTo("unavailable"));
    }

    private static String vector(int dimensions) {
        return "[" + String.join(",", Collections.nCopies(dimensions, "0.01")) + "]";
    }
}
