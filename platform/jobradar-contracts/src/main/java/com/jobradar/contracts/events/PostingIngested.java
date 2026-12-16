package com.jobradar.contracts.events;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.Topics;
import java.time.Instant;
import java.util.UUID;

/** A new posting entered the catalog. {@code postedAt} may be null when the source gives no date. */
public record PostingIngested(UUID postingId, String source, String companyName, String title, String location, RemotePolicy remotePolicy, Instant postedAt, Instant firstSeenAt, Freshness freshness) implements DomainEvent {

    public static final String TYPE = "posting.ingested";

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
