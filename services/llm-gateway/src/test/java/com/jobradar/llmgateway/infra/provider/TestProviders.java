package com.jobradar.llmgateway.infra.provider;

import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolDefinition;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared builders for adapter tests. */
public final class TestProviders {

    public static final JsonMapper JSON = JsonMapper.builder().build();

    private TestProviders() {}

    public static ProviderSettings settings(String id, String protocol, String baseUrl, Map<String, String> options,
            ModelSpec... models) {
        return new ProviderSettings(id, protocol, baseUrl, "test-key", Map.of("X-Extra", "1"), options,
                Duration.ofSeconds(5), List.of(models));
    }

    public static ModelSpec model(String provider, String id, Map<String, Object> extraBody) {
        return new ModelSpec(provider, id, null, EnumSet.allOf(Capability.class), BigDecimal.ZERO, BigDecimal.ZERO, null,
                null, false, extraBody);
    }

    /** System prompt, a user turn, an assistant tool call, its result and a follow-up user turn. */
    public static List<ChatMessage> conversation() {
        return List.of(
                ChatMessage.system("You are JobRadar's copilot."),
                ChatMessage.user("Find java jobs"),
                ChatMessage.assistant("", List.of(new ToolCall("call_9", "search_postings", json("{\"query\":\"java\"}")))),
                ChatMessage.tool("call_9", "[{\"title\":\"Java Developer\"}]"),
                ChatMessage.user("Thanks, which is best?"));
    }

    public static ToolDefinition searchTool() {
        return new ToolDefinition("search_postings", "Search job postings", json("""
                {"type":"object","properties":{"query":{"type":"string"},"limit":{"type":["integer","null"]}},
                 "required":["query"],"additionalProperties":false}"""));
    }

    public static JsonNode json(String text) {
        return JSON.readTree(text);
    }
}
