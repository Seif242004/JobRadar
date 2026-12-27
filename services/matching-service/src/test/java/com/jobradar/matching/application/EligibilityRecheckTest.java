package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.EligibilityFilter;
import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EligibilityRecheckTest {

    private final UserProfileStore users = mock(UserProfileStore.class);
    private final MatchStore matches = mock(MatchStore.class);
    private final MatchScorer scorer = mock(MatchScorer.class);
    private final ProfileSync profiles = mock(ProfileSync.class);
    private final EligibilityRecheck recheck =
            new EligibilityRecheck(users, matches, scorer, profiles, Clock.fixed(NOW, ZoneOffset.UTC));
    private final UserMatchingProfile user =
            new UserMatchingProfile(UUID.randomUUID(), Fixtures.student(), List.of(), List.of());

    @Test
    void whatTimeRuledOutGoesInOneStatementAndNoMatchIsReadWhileTheRulesAreTheSame() {
        when(matches.expire(NOW)).thenReturn(3);

        assertThat(recheck.runNow()).isEqualTo(3);

        verify(matches, never()).visible(any());
    }

    @Test
    void newRulesAreAppliedOncePerUser() {
        var posting = Fixtures.internship(Duration.ofHours(1));
        var stored = new StoredMatch(MatchScorer.ineligible(user.userId(), posting, "x", NOW), posting);
        when(users.checkedUnderOlderRules(EligibilityFilter.VERSION)).thenReturn(List.of(user));
        when(matches.visible(user.userId())).thenReturn(List.of(stored));
        when(scorer.recheckEligibility(user, stored)).thenReturn(true);

        assertThat(recheck.runNow()).isEqualTo(1);

        verify(profiles).scoreNewlyAccepted(user);
        verify(users).markChecked(user.userId(), EligibilityFilter.VERSION);
    }
}
