package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.application.application.port.ProfileDirectory.ProfileFacts;
import com.jobradar.application.application.view.StatsView;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.UserDeleted;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ErasureAndStatsServiceTest {

    private final World world = new World();

    @Test
    void userDeletedErasesEveryRowAndRevokesGmailOnce() {
        world.gmail.callback(stateOf(world.gmail.connect(USER)), "code", null);
        UUID id = world.propose(world.emailPosting("Backend Engineer"));
        world.approvals.approve(USER, id);
        world.gmail.connect(USER);
        world.idempotency.once(USER, "k", "r", () -> new IdempotencyService.Response(200, "{}"));
        UUID otherPosting = world.webPosting("Kept");
        world.proposals.propose(World.OTHER_USER, new ProposalCommand(otherPosting, null, null, null),
                com.jobradar.application.domain.ProposedBy.USER);
        UUID eventId = UUID.randomUUID();

        world.erasure.onUserDeleted(eventId, new UserDeleted(USER));
        world.erasure.onUserDeleted(eventId, new UserDeleted(USER));

        assertThat(world.applications.findAllByUserId(USER)).isEmpty();
        assertThat(world.history.findByUserId(USER)).isEmpty();
        assertThat(world.followUps.rows).isEmpty();
        assertThat(world.ledger.rows).isEmpty();
        assertThat(world.gmailLinks.rows).isEmpty();
        assertThat(world.oauthStates.rows).isEmpty();
        assertThat(world.cvVersions.rows).noneMatch(r -> r.userId().equals(USER));
        assertThat(world.idempotencyKeys.rows).isEmpty();
        assertThat(world.google.revoked).containsExactly("refresh-token-1");
        assertThat(world.applications.findAllByUserId(World.OTHER_USER)).hasSize(1);
    }

    @Test
    void statsShowTodaysCapAndTheFunnel() {
        world.profiles.put(USER, new ProfileFacts("Seif", "seif@example.com", 5, "Africa/Cairo"));
        UUID interview = world.propose(world.emailPosting("Backend Engineer"));
        UUID silent = world.propose(world.emailPosting("Platform Engineer"));
        world.propose(world.webPosting("Data Engineer"));
        world.approvals.approve(USER, interview);
        world.approvals.approve(USER, silent);
        world.clock.advance(Duration.ofDays(3));
        world.statuses.change(USER, interview, ApplicationStatus.INTERVIEW, null);

        StatsView stats = world.stats.stats(USER);

        assertThat(stats.dailyCap()).isEqualTo(5);
        assertThat(stats.approvedToday()).as("the approvals were three days ago").isZero();
        assertThat(stats.capResetsAt()).isEqualTo(Instant.parse("2026-12-19T22:00:00Z"));
        assertThat(stats.byStatus()).containsEntry(ApplicationStatus.INTERVIEW, 1L)
                .containsEntry(ApplicationStatus.SENT, 1L).containsEntry(ApplicationStatus.PROPOSED, 1L);
        assertThat(stats.sent()).isEqualTo(2);
        assertThat(stats.responseRate()).isEqualTo(0.5);
        assertThat(stats.interviewsWithin21Days()).isEqualTo(1);
        assertThat(stats.bySource()).singleElement().satisfies(b -> assertThat(b.key()).isEqualTo("wuzzuf"));
        assertThat(stats.weekly()).hasSize(8);
    }

    @Test
    void statsDegradeToTheDefaultCapWhenProfileIsDown() {
        world.profiles.down = true;

        assertThat(world.stats.stats(USER).dailyCap()).isEqualTo(10);
    }

    private static String stateOf(java.net.URI consent) {
        String query = consent.getRawQuery();
        int start = query.indexOf("state=") + 6;
        int end = query.indexOf('&', start);
        return query.substring(start, end < 0 ? query.length() : end);
    }
}
