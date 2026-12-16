package com.jobradar.notification.application;

import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.Band;
import com.jobradar.notification.application.port.AlertCandidateStore;
import com.jobradar.notification.application.port.ApplicationViewStore;
import com.jobradar.notification.application.port.ApplicationViewStore.TrackedApplication;
import com.jobradar.notification.application.port.DigestRunStore;
import com.jobradar.notification.application.port.DigestRunStore.DigestRun;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.application.port.PreferenceRepository;
import com.jobradar.notification.domain.DigestSchedule;
import com.jobradar.notification.domain.DigestSummary;
import com.jobradar.notification.domain.FollowUpRule;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.notification.domain.NotificationTexts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * The morning digest, at the user's digest time (08:00 by default) in their own time zone: new hot and
 * warm matches since the previous digest, proposals waiting in the review queue, and follow-ups due.
 * Each due follow-up also gets its own in-app reminder. The scheduler calls {@link #runDue()} every few
 * minutes; {@code digest_run} makes sure a day is never sent twice, even with several instances.
 */
@Service
public class DigestService {

    private static final Logger log = LoggerFactory.getLogger(DigestService.class);
    /** The first digest of a new user looks back one day. */
    private static final Duration FIRST_LOOKBACK = Duration.ofDays(1);

    private final PreferenceRepository preferences;
    private final DigestRunStore runs;
    private final AlertCandidateStore candidates;
    private final ApplicationViewStore applications;
    private final PostingLookup postings;
    private final Notifier notifier;
    private final TransactionOperations transactions;
    private final Clock clock;

    public DigestService(PreferenceRepository preferences, DigestRunStore runs, AlertCandidateStore candidates,
            ApplicationViewStore applications, PostingLookup postings, Notifier notifier,
            TransactionOperations transactions, Clock clock) {
        this.preferences = preferences;
        this.runs = runs;
        this.candidates = candidates;
        this.applications = applications;
        this.postings = postings;
        this.notifier = notifier;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** @return the number of users whose digest ran now */
    public int runDue() {
        int ran = 0;
        for (NotificationPreference preference : preferences.findByDigestEnabledTrue()) {
            try {
                // One transaction per user: one user's failure neither blocks nor rolls back the others.
                if (Boolean.TRUE.equals(transactions.execute(status -> runFor(preference)))) {
                    ran++;
                }
            } catch (RuntimeException e) {
                log.warn("Digest for user {} failed", preference.userId(), e);
            }
        }
        return ran;
    }

    private boolean runFor(NotificationPreference preference) {
        UUID userId = preference.userId();
        Instant now = clock.instant();
        Optional<DigestRun> last = runs.lastRun(userId);
        Optional<LocalDate> due = DigestSchedule.dueDay(now, preference.zone(), preference.digestTime(),
                last.map(DigestRun::day));
        if (due.isEmpty() || !runs.tryStart(userId, due.get(), now)) {
            return false;
        }
        LocalDate day = due.get();
        Instant since = last.map(DigestRun::ranAt).orElse(now.minus(FIRST_LOOKBACK));

        List<TrackedApplication> followUps = applications.findFollowUpsDue(userId, now.minus(FollowUpRule.AFTER));
        for (TrackedApplication application : followUps) {
            long days = Duration.between(application.sentAt(), now).toDays();
            notifier.notify(userId, NotificationTexts.followUp(application.applicationId(), application.postingId(),
                    application.postingId() == null ? null : postings.find(application.postingId()).orElse(null),
                    days));
            applications.markFollowUpNotified(application.applicationId(), now);
        }

        DigestSummary summary = new DigestSummary(
                candidates.countNew(userId, Band.HOT, since),
                candidates.countNew(userId, Band.WARM, since),
                applications.countByStatus(userId, ApplicationStatus.PROPOSED),
                followUps.size());
        UUID notificationId = summary.isEmpty()
                ? null
                : notifier.notify(userId, NotificationTexts.digest(summary, day)).orElse(null);
        runs.finish(userId, day, summary, notificationId);
        log.info("Digest for user {} on {}: {}", userId, day, summary);
        return true;
    }
}
