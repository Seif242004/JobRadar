package com.jobradar.matching.application.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** llm-gateway's {@code /v1/chat} with a JSON-schema response format. */
public interface ChatGateway {

    /**
     * @throws DownstreamException on budget exhaustion, no provider, or an unusable answer
     */
    Reply complete(Prompt prompt);

    record Message(String role, String content) {}

    /**
     * @param schemaName the response format's name
     * @param schema     JSON Schema the reply must follow
     */
    record Prompt(UUID userId, String purpose, List<Message> messages, String schemaName, Map<String, Object> schema,
            int maxTokens) {}

    record Reply(String content, String model) {}
}
