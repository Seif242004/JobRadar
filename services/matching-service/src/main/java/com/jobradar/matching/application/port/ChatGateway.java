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

    /**
     * @param provider the provider that answered, such as {@code groq} or {@code mock}; null when unknown
     */
    record Reply(String content, String model, String provider) {

        public Reply(String content, String model) {
            this(content, model, null);
        }

        /** The offline mock answers a schema with placeholder values, which say nothing about fit. */
        public boolean fromMock() {
            return "mock".equalsIgnoreCase(provider);
        }
    }
}
