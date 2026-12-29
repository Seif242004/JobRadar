package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ChatRequest;
import java.util.UUID;

/** A chat call as the gateway receives it: what to ask, and how to route and account for it. */
public record ChatCommand(String profile, UUID userId, String purpose, ChatRequest request) {

    /** What may leave for a provider: the same call without anybody's contact details. */
    ChatCommand withoutContactDetails() {
        return new ChatCommand(profile, userId, purpose, request.withoutContactDetails());
    }
}
