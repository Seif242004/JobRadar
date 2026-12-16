package com.jobradar.llmgateway.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CacheKeysTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static ChatRequest request(Double temperature, ResponseFormat format, String... userTexts) {
        List<ChatMessage> messages = new java.util.ArrayList<>();
        messages.add(ChatMessage.system("You are helpful."));
        for (String t : userTexts) {
            messages.add(ChatMessage.user(t));
        }
        return new ChatRequest(null, messages, List.of(), null, format, temperature, 200);
    }

    @Test
    void whitespaceLineEndingsAndProfileCaseDoNotChangeTheKey() {
        String a = CacheKeys.chatKey("fast", request(0.0, null, "Find   jobs\nin Cairo"));
        String b = CacheKeys.chatKey(" FAST ", request(0.0, null, "  Find   jobs  \r\nin Cairo \n\n"));

        assertThat(a).isEqualTo(b).startsWith("llm:chat:").hasSize("llm:chat:".length() + 64);
    }

    @Test
    void temperatureRepresentationDoesNotMatter() {
        assertThat(CacheKeys.chatKey("fast", request(0.0, null, "x")))
                .isEqualTo(CacheKeys.chatKey("fast", request(-0.0 + 0.0, null, "x")));
    }

    @Test
    void schemaKeyOrderDoesNotChangeTheKey() {
        ResponseFormat one = new ResponseFormat.JsonSchema("answer",
                JSON.readTree("{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"string\"},\"b\":{\"type\":\"number\"}}}"));
        ResponseFormat two = new ResponseFormat.JsonSchema("answer",
                JSON.readTree("{\"properties\":{\"b\":{\"type\":\"number\"},\"a\":{\"type\":\"string\"}},\"type\":\"object\"}"));

        assertThat(CacheKeys.chatKey("fast", request(0.0, one, "x")))
                .isEqualTo(CacheKeys.chatKey("fast", request(0.0, two, "x")));
    }

    @Test
    void meaningfulDifferencesChangeTheKey() {
        String base = CacheKeys.chatKey("fast", request(0.0, null, "x"));

        assertThat(CacheKeys.chatKey("smart", request(0.0, null, "x"))).isNotEqualTo(base);
        assertThat(CacheKeys.chatKey("fast", request(0.0, null, "y"))).isNotEqualTo(base);
        assertThat(CacheKeys.chatKey("fast", request(0.0, null, "x", "x"))).isNotEqualTo(base);
        assertThat(CacheKeys.chatKey("fast", request(0.0, new ResponseFormat.Text(), "x"))).isEqualTo(base);
    }

    @Test
    void onlyDeterministicToolFreeNonStreamedRequestsAreCacheable() {
        ChatRequest withTools = new ChatRequest(null, List.of(ChatMessage.user("x")),
                List.of(new ToolDefinition("t", "d", null)), null, null, 0.0, null);

        assertThat(CacheKeys.cacheable(request(0.0, null, "x"), false)).isTrue();
        assertThat(CacheKeys.cacheable(request(0.0, null, "x"), true)).isFalse();
        assertThat(CacheKeys.cacheable(request(0.2, null, "x"), false)).isFalse();
        assertThat(CacheKeys.cacheable(request(null, null, "x"), false)).isFalse();
        assertThat(CacheKeys.cacheable(withTools, false)).isFalse();
    }

    @Test
    void embeddingKeysDependOnModelDimensionsAndText() {
        ModelRef model = ModelRef.parse("mock/embed");
        String key = CacheKeys.embeddingKey(model, 1024, "java");

        assertThat(key).startsWith("llm:emb:");
        assertThat(CacheKeys.embeddingKey(model, 1024, "java")).isEqualTo(key);
        assertThat(CacheKeys.embeddingKey(model, 512, "java")).isNotEqualTo(key);
        assertThat(CacheKeys.embeddingKey(ModelRef.parse("other/embed"), 1024, "java")).isNotEqualTo(key);
    }
}
