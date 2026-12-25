package com.jobradar.matching.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.contracts.events.FeedbackRecorded;
import com.jobradar.matching.application.port.FeedbackStore;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records what the user did with a match together with the feature vector they were shown, which is
 * exactly what the ranker needs to learn from (docs/v2/08-ai-agent.md, section 3).
 */
@Service
public class FeedbackService {

    private final MatchStore matches;
    private final MatchLookup lookup;
    private final FeedbackStore feedback;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public FeedbackService(MatchStore matches, MatchLookup lookup, FeedbackStore feedback, ApplicationEventPublisher events, Clock clock) {
        this.matches = matches;
        this.lookup = lookup;
        this.feedback = feedback;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Receipt record(UUID userId, UUID postingId, FeedbackKind kind) {
        StoredMatch match = matches.find(userId, postingId).orElse(null);
        if (match == null) {
            // Saving or hiding a posting their filters turn down is still their call; keep it from now on.
            match = lookup.find(userId, postingId).orElseThrow(() -> ApiException.notFound("Match", postingId));
            matches.upsert(match.match());
        }
        Instant now = clock.instant();
        UUID id = UuidV7.next(clock);
        Double fit = match.match().fitScore();
        feedback.save(new FeedbackStore.Entry(id, userId, postingId, kind, fit, match.match().features(), now));
        matches.setFeedback(userId, postingId, kind);
        events.publishEvent(new FeedbackRecorded(userId, postingId, kind, fit));
        return new Receipt(id, postingId, kind, now);
    }

    /**
     * Takes back the last action, so a saved match can be unsaved. Nothing is published: the ranker
     * learns from what the user did, and taking a save back is not a "skip".
     */
    @Transactional
    public void clear(UUID userId, UUID postingId) {
        matches.find(userId, postingId).orElseThrow(() -> ApiException.notFound("Match", postingId));
        matches.clearFeedback(userId, postingId);
    }

    public record Receipt(UUID id, UUID postingId, FeedbackKind kind, Instant createdAt) {}
}
