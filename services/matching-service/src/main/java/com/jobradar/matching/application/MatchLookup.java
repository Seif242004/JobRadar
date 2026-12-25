package com.jobradar.matching.application;

import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.Eligibility;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Finds one match. A posting that the user's filters turn down has no stored match; when someone opens it,
 * the filters run again here, so the page can still say why it is not on their list.
 */
@Component
public class MatchLookup {

    private final MatchStore matches;
    private final PostingStore postings;
    private final UserProfileStore users;
    private final Clock clock;

    public MatchLookup(MatchStore matches, PostingStore postings, UserProfileStore users, Clock clock) {
        this.matches = matches;
        this.postings = postings;
        this.users = users;
        this.clock = clock;
    }

    /** The stored match, or the reason there is none; empty when the posting is unknown or not scored yet. */
    public Optional<StoredMatch> find(UUID userId, UUID postingId) {
        return matches.find(userId, postingId).or(() -> turnedDown(userId, postingId));
    }

    /** The verdict on a posting the user's filters turn down, not stored anywhere. */
    Optional<StoredMatch> turnedDown(UUID userId, UUID postingId) {
        Optional<UserMatchingProfile> user = users.find(userId);
        Optional<PostingSnapshot> posting = user.isEmpty() ? Optional.empty() : postings.find(postingId);
        if (posting.isEmpty()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Eligibility eligibility = EligibilityFilter.check(posting.get(), user.get().preferences(), now);
        return eligibility.eligible() ? Optional.empty() : Optional.of(new StoredMatch(
                MatchScorer.ineligible(userId, posting.get(), eligibility.reason(), now), posting.get()));
    }
}
