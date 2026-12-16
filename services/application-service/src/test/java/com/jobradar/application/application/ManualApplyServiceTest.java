package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.web.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManualApplyServiceTest {

    private final World world = new World();

    @Test
    void aPostingWithNoApplicationIsTrackedAsAppliedWithAFollowUpAndNoReviewQueueItem() {
        UUID postingId = world.webPosting("Software Engineering Intern");

        ManualApplyService.Recorded recorded = world.manualApply.recordApplied(USER, postingId, null);

        assertThat(recorded.created()).isTrue();
        assertThat(recorded.application().status()).isEqualTo(ApplicationStatus.APPLIED_MANUALLY);
        Application stored = world.applications.findByUserIdAndPostingId(USER, postingId).orElseThrow();
        assertThat(stored.postingTitle()).isEqualTo("Software Engineering Intern");
        assertThat(stored.sentAt()).isEqualTo(world.clock.instant());
        assertThat(world.history.rows).extracting(e -> e.toStatus())
                .containsExactly(ApplicationStatus.PROPOSED, ApplicationStatus.APPLIED_MANUALLY);
        assertThat(world.history.rows.getLast().note()).isEqualTo(ManualApplyService.APPLIED_ON_SITE);
        assertThat(world.history.rows).allSatisfy(e -> assertThat(e.actor()).isEqualTo(Actor.USER));
        assertThat(world.followUps.rows.values()).singleElement()
                .satisfies(f -> assertThat(f.status()).isEqualTo(FollowUpStatus.SCHEDULED));
        // Nothing waits for review, so no "new proposal" notification is triggered.
        assertThat(world.events(ApplicationProposed.class)).isEmpty();
        assertThat(world.events(ApplicationSent.class)).hasSize(1);
        assertThat(world.mailer.sent).isEmpty();
    }

    @Test
    void aWaitingProposalMovesToAppliedInsteadOfASecondApplication() {
        UUID postingId = world.emailPosting("Backend Engineer");
        UUID proposed = world.propose(postingId);

        ManualApplyService.Recorded recorded = world.manualApply.recordApplied(USER, postingId, "  used their form ");

        assertThat(recorded.created()).isFalse();
        assertThat(recorded.application().id()).isEqualTo(proposed);
        assertThat(recorded.application().status()).isEqualTo(ApplicationStatus.APPLIED_MANUALLY);
        assertThat(world.applications.rows).hasSize(1);
        assertThat(world.history.rows.getLast().note()).isEqualTo("used their form");
        assertThat(world.mailer.sent).as("the drafted email is never sent").isEmpty();
    }

    @Test
    void repeatingTheTapChangesNothing() {
        UUID postingId = world.webPosting("Data Intern");
        world.manualApply.recordApplied(USER, postingId, null);
        int historyRows = world.history.rows.size();
        world.clock.advance(java.time.Duration.ofDays(3));

        ManualApplyService.Recorded again = world.manualApply.recordApplied(USER, postingId, null);

        assertThat(again.created()).isFalse();
        assertThat(again.application().status()).isEqualTo(ApplicationStatus.APPLIED_MANUALLY);
        assertThat(world.history.rows).hasSize(historyRows);
        assertThat(world.followUps.rows).hasSize(1);
        Application stored = world.applications.rows.values().iterator().next();
        assertThat(stored.sentAt()).as("the follow-up clock is not reset").isBefore(world.clock.instant());
    }

    @Test
    void anUnknownPostingIsA404() {
        assertThatThrownBy(() -> world.manualApply.recordApplied(USER, UUID.randomUUID(), null))
                .isInstanceOf(ApiException.class);
        assertThat(world.applications.rows).isEmpty();
    }

    @Test
    void theTrackerCanFindTheApplicationForAPosting() {
        UUID postingId = world.webPosting("Data Intern");
        assertThat(world.queries.forPosting(USER, postingId).items()).isEmpty();

        world.manualApply.recordApplied(USER, postingId, null);

        assertThat(world.queries.forPosting(USER, postingId).items()).singleElement()
                .satisfies(a -> assertThat(a.postingId()).isEqualTo(postingId));
        assertThat(world.queries.forPosting(UUID.randomUUID(), postingId).items()).as("scoped to the caller").isEmpty();
    }
}
