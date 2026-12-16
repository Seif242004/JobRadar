package com.jobradar.application.domain;

import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.UUID;

/**
 * What application-service needs to know about a posting, read from ingestion-service when the
 * proposal is made and snapshotted on the application.
 */
public record PostingFacts(UUID postingId, String title, String companyName, String source, ApplyChannel applyChannel,
        String applyUrl, String applyEmail, Instant closedAt) {

    public PostingFacts {
        applyChannel = applyChannel == null ? ApplyChannel.UNKNOWN : applyChannel;
    }

    public boolean isClosed() {
        return closedAt != null;
    }
}
