package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.UUID;

/** A posting disappeared from its source or passed its deadline. */
public record PostingClosed(UUID postingId, String reason) implements DomainEvent {

    public static final String TYPE = "posting.closed";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String topic() {
        return Topics.POSTING;
    }

    @Override
    public String key() {
        return postingId.toString();
    }
}
