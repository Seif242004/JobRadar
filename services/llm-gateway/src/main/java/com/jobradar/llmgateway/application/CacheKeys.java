package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.ToolCall;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/**
 * Cache keys are SHA-256 hashes of a canonical form of the request, so two requests that mean the same thing
 * share an entry: object keys are sorted, null and empty fields dropped, line endings and trailing
 * whitespace normalised, numbers written in one form. Who asks (user, purpose) is not part of the key; the
 * same prompt gets the same deterministic answer whoever sends it.
 */
public final class CacheKeys {

    private CacheKeys() {}

    /** Only deterministic, tool-free, non-streamed requests are cacheable. */
    public static boolean cacheable(ChatRequest request, boolean streaming) {
        return !streaming && request.tools().isEmpty() && request.temperature() != null
                && request.temperature() == 0.0;
    }

    public static String chatKey(String profile, ChatRequest request) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("profile", profile.trim().toLowerCase(Locale.ROOT));
        List<Object> messages = new ArrayList<>();
        for (ChatMessage m : request.messages()) {
            Map<String, Object> msg = new TreeMap<>();
            msg.put("role", m.role().wire());
            putIfPresent(msg, "content", normalizeText(m.content()));
            putIfPresent(msg, "toolCallId", m.toolCallId());
            if (m.hasToolCalls()) {
                List<Object> calls = new ArrayList<>();
                for (ToolCall call : m.toolCalls()) {
                    Map<String, Object> c = new TreeMap<>();
                    putIfPresent(c, "id", call.id());
                    c.put("name", call.name());
                    putIfPresent(c, "arguments", call.arguments());
                    calls.add(c);
                }
                msg.put("toolCalls", calls);
            }
            messages.add(msg);
        }
        canonical.put("messages", messages);
        if (request.responseFormat() instanceof ResponseFormat.JsonSchema json) {
            canonical.put("format", Map.of("name", json.name(), "schema", json.schema()));
        }
        putIfPresent(canonical, "temperature", request.temperature() == null ? null
                : new BigDecimal(request.temperature().toString()).stripTrailingZeros().toPlainString());
        putIfPresent(canonical, "maxTokens", request.maxTokens());
        return "llm:chat:" + sha256(write(canonical));
    }

    public static String embeddingKey(ModelRef model, int dimensions, String text) {
        return "llm:emb:" + sha256(model + "|" + dimensions + "|" + text);
    }

    static String normalizeText(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String unified = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder out = new StringBuilder(unified.length());
        for (String line : unified.split("\n", -1)) {
            out.append(line.stripTrailing()).append('\n');
        }
        String result = out.toString().strip();
        return result.isEmpty() ? null : result;
    }

    private static void putIfPresent(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    /** Writes a deterministic JSON-like string; JSON nodes are canonicalised recursively. */
    static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        append(sb, value);
        return sb.toString();
    }

    private static void append(StringBuilder sb, Object value) {
        switch (value) {
            case null -> sb.append("null");
            case JsonNode node -> appendNode(sb, node);
            case Map<?, ?> map -> {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> e : new TreeMap<>(map).entrySet()) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    appendString(sb, String.valueOf(e.getKey()));
                    sb.append(':');
                    append(sb, e.getValue());
                }
                sb.append('}');
            }
            case List<?> list -> {
                sb.append('[');
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    append(sb, list.get(i));
                }
                sb.append(']');
            }
            case String s -> appendString(sb, s);
            default -> sb.append(value);
        }
    }

    private static void appendNode(StringBuilder sb, JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                if (!e.getValue().isNull()) {
                    sorted.put(e.getKey(), e.getValue());
                }
            }
            append(sb, sorted);
        } else if (node.isArray()) {
            append(sb, new ArrayList<Object>(node.values()));
        } else if (node.isString()) {
            appendString(sb, node.asString());
        } else if (node.isNumber()) {
            sb.append(node.decimalValue().stripTrailingZeros().toPlainString());
        } else {
            sb.append(node.toString());
        }
    }

    private static void appendString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                default -> sb.append(c);
            }
        }
        sb.append('"');
    }

    static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
