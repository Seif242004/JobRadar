package com.jobradar.agent.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * A user message. {@code context.postingId} tells the copilot which posting the user has open, so
 * "this job" has a referent.
 */
record SendMessageRequest(@NotBlank @Size(max = 4000) String content, Context context) {

    record Context(UUID postingId) {}

    UUID postingId() {
        return context == null ? null : context.postingId();
    }
}
