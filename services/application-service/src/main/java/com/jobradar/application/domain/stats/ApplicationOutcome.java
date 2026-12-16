package com.jobradar.application.domain.stats;

import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ApplicationStateMachine;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * One application reduced to the facts the outcome metrics need, derived from its history rows (never
 * estimated from the current status alone: an application now REJECTED may have had an interview).
 *
 * @param sentAt           when it reached the employer (SENT or APPLIED_MANUALLY), null if it never did
 * @param firstResponseAt  first REPLIED, INTERVIEW, OFFER or REJECTED in the history
 * @param firstInterviewAt first INTERVIEW (or OFFER, which implies one) in the history
 */
public record ApplicationOutcome(UUID id, ApplicationStatus status, String source, UUID cvVersionId, Instant sentAt,
        Instant firstResponseAt, Instant firstInterviewAt) {

    public static ApplicationOutcome of(Application application, List<HistoryEntry> history) {
        List<HistoryEntry> ordered = history.stream().sorted(Comparator.comparing(HistoryEntry::occurredAt)).toList();
        Instant response = ordered.stream().filter(e -> ApplicationStateMachine.isResponse(e.toStatus()))
                .map(HistoryEntry::occurredAt).findFirst().orElse(null);
        Instant interview = ordered.stream()
                .filter(e -> e.toStatus() == ApplicationStatus.INTERVIEW || e.toStatus() == ApplicationStatus.OFFER)
                .map(HistoryEntry::occurredAt).findFirst().orElse(null);
        return new ApplicationOutcome(application.id(), application.status(), application.postingSource(),
                application.cvVersionId(), application.sentAt(), response, interview);
    }

    public boolean wasSent() {
        return sentAt != null;
    }

    public boolean responded() {
        return firstResponseAt != null;
    }
}
