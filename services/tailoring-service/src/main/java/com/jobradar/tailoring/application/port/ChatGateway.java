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

    record Reply(String content, String model) {}
}
