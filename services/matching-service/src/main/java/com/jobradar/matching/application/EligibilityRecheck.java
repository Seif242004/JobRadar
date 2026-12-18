package com.jobradar.matching.application;

import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.UserMatchingProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * At startup, runs the hard filters again on every match a user can see, on a background thread. A
 * match stored before a rule existed (an office or admin job shown on a software track) leaves the
 * list without waiting for the user's next profile change. Only the filters run: no embedding, ranker
 * or LLM call, so it is cheap.
 */
@Component
@ConditionalOnProperty(name = "jobradar.matching.eligibility-recheck.enabled", havingValue = "true",
        matchIfMissing = true)
class EligibilityRecheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EligibilityRecheck.class);

    private final UserProfileStore users;
    private final MatchStore matches;
    private final MatchScorer scorer;

    EligibilityRecheck(UserProfileStore users, MatchStore matches, MatchScorer scorer) {
        this.users = users;
        this.matches = matches;
        this.scorer = scorer;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("eligibility-recheck").start(this::runNow);
    }

    /** @return how many matches were taken off the users' lists */
    int runNow() {
        int removed = 0;
        try {
            for (UserMatchingProfile user : users.findAll()) {
                for (MatchStore.StoredMatch stored : matches.visible(user.userId())) {
                    if (scorer.recheckEligibility(user, stored.posting())) {
                        removed++;
                    }
                }
            }
            if (removed > 0) {
                log.info("Took {} matches off the lists under the current filters", removed);
            }
        } catch (RuntimeException e) {
            // Not fatal: the matches stay listed until the next start or the user's next profile change.
            log.warn("Eligibility re-check stopped after {} matches: {}", removed, e.toString());
        }
        return removed;
    }
}
