package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** The user applied to, skipped, saved or hid a posting; the ranker learns from it. */
public record FeedbackRecorded(UUID userId, UUID postingId, FeedbackKind kind, Double fitScore) implements DomainEvent {

    public static final String TYPE = "feedback.recorded";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.FEEDBACK;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
