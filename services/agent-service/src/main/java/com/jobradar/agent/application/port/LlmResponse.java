package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.chat.ChatMessage;
import java.math.BigDecimal;

/**
 * The gateway's answer (the {@code done} event of a stream, or the body of {@code POST /v1/chat}).
 *
 * @param finishReason {@code stop}, {@code tool_calls}, {@code length} or {@code content_filter}
 */
public record LlmResponse(String id, String provider, String model, ChatMessage message, String finishReason,
        Usage usage) {

    public LlmResponse {
        usage = usage == null ? Usage.NONE : usage;
    }

    public record Usage(int inputTokens, int outputTokens, BigDecimal costUsd) {
        public static final Usage NONE = new Usage(0, 0, BigDecimal.ZERO);

        public Usage {
            costUsd = costUsd == null ? BigDecimal.ZERO : costUsd;
        }
    }
}
