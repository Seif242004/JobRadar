package com.jobradar.tailoring.application;

import com.jobradar.contracts.events.MatchScored;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.PostingCatalog;
import com.jobradar.tailoring.application.port.ProfileDirectory;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.TailorPolicy;
import com.jobradar.tailoring.domain.TailorTrigger;
import com.jobradar.tailoring.domain.profile.Profile;
import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reacts to {@code match.scored}: a strong, eligible match gets a CV without the user asking, once
 * per (user, posting). Failures that may pass (a service down, storage unreachable) are rethrown so
 * Kafka redelivers the event; a CV that cannot fit on a page is final and only recorded.
 */
public class AutoTailoring {

    private static final Logger log = LoggerFactory.getLogger(AutoTailoring.class);

    /** What happened to one event; logged and asserted on in tests. */
    public enum Outcome {
        TAILORED,
        NOT_STRONG_ENOUGH,
        ALREADY_TAILORED,
        NO_PROFILE,
        NO_CONFIRMED_BULLETS,
        POSTING_GONE,
        FAILED
    }

    private final TailorPolicy policy;
    private final CvVersionStore versions;
    private final ProfileDirectory profiles;
    private final PostingCatalog postings;
    private final TailoringRunner runner;
    private final TransactionTemplate tx;
    private final TailoringSettings settings;
    private final Clock clock;

    public AutoTailoring(TailorPolicy policy, CvVersionStore versions, ProfileDirectory profiles,
            PostingCatalog postings, TailoringRunner runner, TransactionTemplate tx, TailoringSettings settings,
            Clock clock) {
        this.policy = policy;
        this.versions = versions;
        this.profiles = profiles;
        this.postings = postings;
        this.runner = runner;
        this.tx = tx;
        this.settings = settings;
        this.clock = clock;
    }

    public Outcome onMatchScored(MatchScored match) {
        Outcome outcome = handle(match);
        log.info("match.scored user={} posting={} band={} fit={} outcome={}", match.userId(), match.postingId(),
                match.band(), match.fitScore(), outcome);
        return outcome;
    }

    private Outcome handle(MatchScored match) {
        if (!policy.shouldTailor(match)) {
            return Outcome.NOT_STRONG_ENOUGH;
        }
        // A re-score of the same posting (or a redelivery) must not produce a second CV. A PENDING row
        // older than the stale limit belongs to a run that crashed, and no longer counts.
        if (versions.hasLiveVersion(match.userId(), match.postingId(),
                clock.instant().minus(settings.pendingStaleAfter()))) {
            return Outcome.ALREADY_TAILORED;
        }
        Optional<Profile> profile = profiles.find(match.userId());
        if (profile.isEmpty()) {
            return Outcome.NO_PROFILE;
        }
        if (profile.get().selectableBullets().isEmpty()) {
            return Outcome.NO_CONFIRMED_BULLETS;
        }
        Optional<Posting> posting = postings.find(match.postingId());
        if (posting.isEmpty() || posting.get().closed()) {
            return Outcome.POSTING_GONE;
        }

        CvVersion pending = tx.execute(status ->
                runner.createPending(match.userId(), posting.get(), null, TailorTrigger.AUTO));
        try {
            runner.run(pending, profile.get(), posting.get());
            return Outcome.TAILORED;
        } catch (CvDoesNotFitException e) {
            // Retrying cannot help: the profile's fixed parts are too long. The FAILED row says why.
            return Outcome.FAILED;
        }
    }
}
