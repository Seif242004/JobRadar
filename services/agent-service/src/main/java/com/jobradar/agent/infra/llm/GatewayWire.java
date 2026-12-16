package com.jobradar.agent.infra.llm;

import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ChatRole;
import com.jobradar.agent.domain.chat.ToolCall;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Translation between this service's chat model and llm-gateway's JSON ({@code POST /v1/chat}, see
 * docs/v2/16-internal-apis.md). Kept apart from the HTTP code so both directions are unit-testable.
 */
final class GatewayWire {

    private final JsonMapper json;

    GatewayWire(JsonMapper json) {
        this.json = json;
    }

    ObjectNode request(LlmRequest request) {
        ObjectNode body = json.createObjectNode();
        body.put("profile", request.profile());
        if (request.userId() != null) {
            body.put("userId", request.userId().toString());
        }
        body.put("purpose", request.purpose());
        ArrayNode messages = body.putArray("messages");
        for (ChatMessage m : request.messages()) {
            ObjectNode node = messages.addObject();
            node.put("role", m.role().wire());
            node.put("content", m.content());
            if (m.hasToolCalls()) {
                ArrayNode calls = node.putArray("toolCalls");
                for (ToolCall call : m.toolCalls()) {
                    ObjectNode c = calls.addObject();
                    c.put("id", call.id());
                    c.put("name", call.name());
                    c.set("arguments", call.arguments() == null ? json.createObjectNode() : call.arguments());
                }
            }
            if (m.toolCallId() != null) {
                node.put("toolCallId", m.toolCallId());
            }
        }
        if (!request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (LlmRequest.ToolSpec tool : request.tools()) {
                ObjectNode t = tools.addObject();
                t.put("name", tool.name());
                t.put("description", tool.description());
                t.set("parameters", tool.parameters());
            }
        }
        if (request.responseFormat() != null) {
            body.set("responseFormat", request.responseFormat());
        }
        body.put("temperature", request.temperature());
        body.put("maxTokens", request.maxTokens());
        return body;
    }

    LlmResponse response(JsonNode body) {
        JsonNode message = body.path("message");
        List<ToolCall> calls = new ArrayList<>();
        int index = 0;
        for (JsonNode call : message.path("toolCalls")) {
            index++;
            String id = call.path("id").isString() && !call.path("id").asString().isBlank()
                    ? call.path("id").asString() : "call_" + index;
            calls.add(new ToolCall(id, call.path("name").asString(""), arguments(call.path("arguments"))));
        }
        ChatMessage assistant = new ChatMessage(ChatRole.ASSISTANT, message.path("content").asString(""), calls, null);
        JsonNode usage = body.path("usage");
        BigDecimal cost = usage.path("costUsd").isNumber() ? usage.get("costUsd").decimalValue() : BigDecimal.ZERO;
        return new LlmResponse(body.path("id").asString(null), body.path("provider").asString(null),
                body.path("model").asString(null), assistant,
                body.path("finishReason").asString("stop").toLowerCase(Locale.ROOT),
                new LlmResponse.Usage(usage.path("inputTokens").asInt(0), usage.path("outputTokens").asInt(0), cost));
    }

    /**
     * The gateway keeps a model's malformed arguments as a JSON string; a string that is in fact a JSON
     * object is parsed, anything else is passed on so validation can tell the model what was wrong.
     */
    JsonNode arguments(JsonNode raw) {
        if (raw == null || raw.isMissingNode() || raw.isNull()) {
            return json.createObjectNode();
        }
        if (raw.isString()) {
            try {
                JsonNode parsed = json.readTree(raw.asString());
                return parsed == null ? raw : parsed;
            } catch (JacksonException e) {
                return raw;
            }
        }
        return raw;
    }

    /** The slug at the end of a problem {@code type} URI ({@code …/problems/budget-exhausted}). */
    static String slug(JsonNode problem) {
        String type = problem == null ? "" : problem.path("type").asString("");
        int slash = type.lastIndexOf('/');
        String slug = slash >= 0 ? type.substring(slash + 1) : type;
        return slug.isBlank() ? "gateway-error" : slug;
    }

    static String detail(JsonNode problem, String fallback) {
        if (problem == null) {
            return fallback;
        }
        String detail = problem.path("detail").asString("");
        if (!detail.isBlank()) {
            return detail;
        }
        String title = problem.path("title").asString("");
        return title.isBlank() ? fallback : title;
    }
}
