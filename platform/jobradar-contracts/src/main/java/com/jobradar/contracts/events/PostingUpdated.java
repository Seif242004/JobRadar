package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.util.List;
import java.util.UUID;

/** Fields of a known posting changed (for example the description was enriched). */
public record PostingUpdated(UUID postingId, List<String> fields) implements DomainEvent {

    public static final String TYPE = "posting.updated";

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
