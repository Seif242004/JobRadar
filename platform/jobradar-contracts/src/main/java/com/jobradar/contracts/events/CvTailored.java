package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** A one-page CV was prepared for a posting from the user's own bullets. */
public record CvTailored(UUID userId, UUID postingId, UUID cvVersionId, double atsScore, String pdfKey) implements DomainEvent {

    public static final String TYPE = "cv.tailored";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.CV;
    }

    @Override
    public String key() {
        return userId.toString();
    }
}
