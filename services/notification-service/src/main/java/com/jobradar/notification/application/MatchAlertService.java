package com.jobradar.notification.application;

import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.notification.application.port.AlertCandidateStore;
import com.jobradar.notification.application.port.PendingBatchStore;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.AlertCandidate;
import com.jobradar.notification.domain.AlertDecision;
import com.jobradar.notification.domain.AlertOutcome;
import com.jobradar.notification.domain.MatchAlertPolicy;
import com.jobradar.notification.domain.NotificationTexts;
import com.jobradar.notification.domain.PostingInfo;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Turns scored matches and tailored CVs into alerts. Both events update one correlation row per
 * (user, posting); after each update {@link MatchAlertPolicy} decides whether to push now, wait for
 * the CV, batch, or do nothing. A strong hot match that is still waiting is re-examined by
 * {@link #recheckDue()} once its wait is over.
 */
@Service
public class MatchAlertService {

    private static final Logger log = LoggerFactory.getLogger(MatchAlertService.class);
    private static final int RECHECK_BATCH = 200;
    private static final Duration RECHECK_LEASE = Duration.ofMinutes(5);
    /** Correlation rows are kept this long for the digest counts and late CVs. */
    private static final Duration RETENTION = Duration.ofDays(14);

    private final AlertCandidateStore candidates;
    private final PendingBatchStore batches;
    private final PreferencesService preferences;
    private final PostingLookup postings;
    private final Notifier notifier;
    private final IdempotentConsumer idempotency;
    private final TransactionOperations transactions;
    private final MatchAlertPolicy policy;
    private final Clock clock;

    public MatchAlertService(AlertCandidateStore candidates, PendingBatchStore batches, PreferencesService preferences,
            PostingLookup postings, Notifier notifier, IdempotentConsumer idempotency, TransactionOperations transactions,
            NotificationSettings settings, Clock clock) {
        this.candidates = candidates;
        this.batches = batches;
        this.preferences = preferences;
        this.postings = postings;
        this.notifier = notifier;
        this.idempotency = idempotency;
        this.transactions = transactions;
        this.policy = new MatchAlertPolicy(settings.applyNowMaxAge(), settings.cvWaitWindow());
        this.clock = clock;
    }

    /** @param occurredAt when matching scored it; with {@code ageMinutes} it pins the posting's age */
    @Transactional
    public void onMatchScored(UUID eventId, Instant occurredAt, MatchScored event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        Instant now = clock.instant();
        Instant scoredAt = occurredAt == null ? now : occurredAt;
        AlertCandidate candidate = candidates.recordMatch(event.userId(), event.postingId(), event.band(),
                event.eligible(), event.fitScore(), scoredAt.minus(Duration.ofMinutes(Math.max(0, event.ageMinutes()))),
                now);
        evaluate(candidate, now);
    }

    @Transactional
    public void onCvTailored(UUID eventId, CvTailored event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        Instant now = clock.instant();
        evaluate(candidates.recordCv(event.userId(), event.postingId(), event.cvVersionId(), event.atsScore(), now), now);
    }

    @Transactional
    public void onSavedClosing(UUID eventId, SavedJobClosing event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        LocalDate day = LocalDate.ofInstant(event.deadline(), preferences.getOrCreate(event.userId(), null).zone());
        notifier.notify(event.userId(), NotificationTexts.savedClosing(event.postingId(),
                postings.find(event.postingId()).orElse(null), day));
    }

    /** Strong hot matches whose wait for a CV is over: apply-now if the CV came, else a plain hot push. */
    public int recheckDue() {
        Instant now = clock.instant();
        List<AlertCandidate> due = candidates.claimDueForRecheck(now, RECHECK_LEASE, RECHECK_BATCH);
        for (AlertCandidate candidate : due) {
            try {
                transactions.executeWithoutResult(status -> evaluate(candidate, clock.instant()));
            } catch (RuntimeException e) {
                log.warn("Recheck of posting {} for user {} failed", candidate.postingId(), candidate.userId(), e);
            }
        }
        candidates.purgeOlderThan(now.minus(RETENTION));
        return due.size();
    }

    private void evaluate(AlertCandidate c, Instant now) {
        int minFit = preferences.getOrCreate(c.userId(), null).applyNowMinFit();
        AlertDecision decision = policy.decide(c, minFit, now);
        switch (decision) {
            case AlertDecision.ApplyNow a -> {
                notifier.notify(c.userId(), NotificationTexts.applyNow(c.postingId(), posting(c), c.fitScore(),
                        c.atsScore(), ageMinutes(c, now)));
                candidates.markOutcome(c.userId(), c.postingId(), AlertOutcome.APPLY_NOW, now);
            }
            case AlertDecision.HotPush h -> {
                notifier.notify(c.userId(), NotificationTexts.hotMatch(c.postingId(), posting(c), c.fitScore(),
                        ageMinutes(c, now)));
                candidates.markOutcome(c.userId(), c.postingId(), AlertOutcome.HOT_PUSH, now);
            }
            case AlertDecision.Batch b -> {
                batches.enqueue(c.userId(), c.postingId(), c.fitScore(), now);
                candidates.markOutcome(c.userId(), c.postingId(), AlertOutcome.WARM_BATCH, now);
            }
            case AlertDecision.WaitForCv w -> candidates.recheckAt(c.userId(), c.postingId(), w.until());
            // Clears a pending recheck (the match turned ineligible or was already pushed meanwhile).
            case AlertDecision.Nothing n -> candidates.recheckAt(c.userId(), c.postingId(), null);
        }
    }

    private PostingInfo posting(AlertCandidate c) {
        return postings.find(c.postingId()).orElse(null);
    }

    private static long ageMinutes(AlertCandidate c, Instant now) {
        return Math.max(0, Duration.between(c.postedAt(), now).toMinutes());
    }
}
