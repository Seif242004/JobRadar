package com.jobradar.agent.application.tool;

import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.domain.ConversationMode;
import java.util.Objects;
import java.util.UUID;

/**
 * Who a tool runs for. {@code userId} is the verified JWT subject; user-facing downstream calls carry the
 * user's own token (the starter's interceptor adds it from the propagated security context), so each
 * service scopes the call to this user as well.
 */
public record ToolContext(UUID userId, UUID conversationId, UUID runId, ConversationMode mode,
        Cancellation cancellation) {

    public ToolContext {
        Objects.requireNonNull(userId, "userId");
        cancellation = cancellation == null ? Cancellation.none() : cancellation;
        mode = mode == null ? ConversationMode.GENERAL : mode;
    }
}
