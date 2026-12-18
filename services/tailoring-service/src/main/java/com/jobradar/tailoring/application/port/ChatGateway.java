package com.jobradar.tailoring.application.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** llm-gateway {@code POST /v1/chat} with a JSON-schema response format. */
public interface ChatGateway {

    /** @throws DownstreamException when the gateway is unavailable or the budget is spent */
    Reply complete(Prompt prompt);

    record Message(String role, String content) {
        public static Message system(String content) {
            return new Message("system", content);
        }

        public static Message user(String content) {
            return new Message("user", content);
        }

        public static Message assistant(String content) {
            return new Message("assistant", content);
        }
    }

    record Prompt(UUID userId, String purpose, List<Message> messages, String schemaName, Map<String, Object> schema,
            int maxTokens) {}

    /**
     * @param provider the provider that answered, such as {@code nvidia} or {@code mock}; null when unknown
     */
    record Reply(String content, String model, String provider) {

        public Reply(String content, String model) {
            this(content, model, null);
        }

        /** The offline mock fills a schema with placeholders; its answer is never a real choice. */
        public boolean fromMock() {
            return "mock".equals(provider);
        }
    }
}
