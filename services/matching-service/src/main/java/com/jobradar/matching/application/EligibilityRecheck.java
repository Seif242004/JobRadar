package com.jobradar.matching.application;

import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * At startup, on a background thread, takes matches off the lists that no longer belong there.
 *
 * <p>Two things can happen to a match without anyone changing a profile. Time passes: its deadline goes by
 * or it outgrows the user's age limit, which one statement in the database settles for everyone. Or a new
 * release changes the rules (an office job shown on a software track): then, once per user and version of
 * the rules, every match they can see goes through the filters again, and the open postings that were turned
 * down before get their chance. That second check reads each posting's text, and the refresh job starts about 30 times a day, so it must not run at every start.
 */
@Component
@ConditionalOnProperty(name = "jobradar.matching.eligibility-recheck.enabled", havingValue = "true",
        matchIfMissing = true)
class EligibilityRecheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EligibilityRecheck.class);

    private final UserProfileStore users;
    private final MatchStore matches;
    private final MatchScorer scorer;
    private final ProfileSync profiles;
    private final Clock clock;

    EligibilityRecheck(UserProfileStore users, MatchStore matches, MatchScorer scorer, ProfileSync profiles,
            Clock clock) {
        this.users = users;
        this.matches = matches;
        this.scorer = scorer;
        this.profiles = profiles;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("eligibility-recheck").start(this::runNow);
    }

    /** @return how many matches were taken off the users' lists */
    int runNow() {
        int removed = 0;
        try {
            removed = matches.expire(clock.instant());
            for (UserMatchingProfile user : users.checkedUnderOlderRules(EligibilityFilter.VERSION)) {
                for (MatchStore.StoredMatch stored : matches.visible(user.userId())) {
                    if (scorer.recheckEligibility(user, stored)) {
                        removed++;
                    }
                }
                int looked = profiles.scoreNewlyAccepted(user);
                log.info("Looked at {} more open postings for user {} under the new filters", looked, user.userId());
                users.markChecked(user.userId(), EligibilityFilter.VERSION);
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
