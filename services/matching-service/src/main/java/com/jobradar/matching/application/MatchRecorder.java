package com.jobradar.matching.application;

import com.jobradar.contracts.events.MatchScored;
import com.jobradar.matching.application.port.MatchStore;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a match and its event in one transaction: Spring Modulith writes the event to the outbox
 * table in the same commit and externalizes it to Kafka afterwards, so the row and the event never disagree.
 */
@Service
public class MatchRecorder {

    private final MatchStore matches;
    private final ApplicationEventPublisher events;

    public MatchRecorder(MatchStore matches, ApplicationEventPublisher events) {
        this.matches = matches;
        this.events = events;
    }

    /** @param event the news for the other services, or null when there is none */
    @Transactional
    public void record(MatchRecord match, MatchScored event) {
        matches.upsert(match);
        if (event != null) {
            events.publishEvent(event);
        }
    }

    /** Takes a match the user never acted on off the list for good. */
    @Transactional
    public void remove(UUID userId, UUID postingId, MatchScored event) {
        matches.delete(userId, postingId);
        if (event != null) {
            events.publishEvent(event);
        }
    }
}
