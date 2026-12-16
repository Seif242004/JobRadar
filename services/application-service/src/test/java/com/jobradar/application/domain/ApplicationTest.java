package com.jobradar.application.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApplicationTest {

    private final Instant later = Samples.NOW.plus(Duration.ofHours(1));

    @Test
    void aProposalStartsInTheQueueWithItsCreationInTheHistory() {
        Application application = Samples.emailApplication();

        assertThat(application.status()).isEqualTo(ApplicationStatus.PROPOSED);
        HistoryEntry created = application.creationEntry(Actor.SYSTEM, null);
        assertThat(created.fromStatus()).isNull();
        assertThat(created.toStatus()).isEqualTo(ApplicationStatus.PROPOSED);
        assertThat(created.occurredAt()).isEqualTo(Samples.NOW);
    }

    @Test
    void everyTransitionReturnsItsHistoryRow() {
        Application application = Samples.emailApplication();

        HistoryEntry approved = application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, "  looks good ", later);

        assertThat(application.status()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(application.approvedAt()).isEqualTo(later);
        assertThat(approved.applicationId()).isEqualTo(application.id());
        assertThat(approved.fromStatus()).isEqualTo(ApplicationStatus.PROPOSED);
        assertThat(approved.toStatus()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(approved.actor()).isEqualTo(Actor.USER);
        assertThat(approved.note()).isEqualTo("looks good");
    }

    @Test
    void anIllegalTransitionChangesNothing() {
        Application application = Samples.emailApplication();

        assertThatThrownBy(() -> application.transitionTo(ApplicationStatus.SENT, Actor.USER, null, later))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessageContaining("PROPOSED cannot move to SENT");
        assertThat(application.status()).isEqualTo(ApplicationStatus.PROPOSED);
        assertThat(application.updatedAt()).isEqualTo(Samples.NOW);
    }

    @Test
    void markingSentRecordsTheProviderMessageAndClearsAnEarlierError() {
        Application application = Samples.emailApplication();
        application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, null, later);
        application.recordSendFailure("Gmail said no", later);

        HistoryEntry sent = application.markSent("gmail-123", later.plusSeconds(5));

        assertThat(application.status()).isEqualTo(ApplicationStatus.SENT);
        assertThat(application.sentAt()).isEqualTo(later.plusSeconds(5));
        assertThat(application.externalMessageId()).isEqualTo("gmail-123");
        assertThat(application.lastSendError()).isNull();
        assertThat(sent.actor()).isEqualTo(Actor.SYSTEM);
    }

    @Test
    void applyingManuallyCountsAsReachingTheEmployer() {
        Application application = Samples.emailApplication();

        application.transitionTo(ApplicationStatus.APPLIED_MANUALLY, Actor.USER, null, later);

        assertThat(application.sentAt()).isEqualTo(later);
    }

    @Test
    void theCoverNoteIsEditableOnlyWhileProposed() {
        Application application = Samples.emailApplication();
        application.editCoverNote("  New note  ", later);
        assertThat(application.coverNote()).isEqualTo("New note");
        application.editCoverNote("   ", later);
        assertThat(application.coverNote()).isNull();

        application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, null, later);
        assertThatThrownBy(() -> application.editCoverNote("too late", later)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aNewerCvReplacesTheOldOneOnlyBeforeApproval() {
        Application application = Samples.emailApplication();
        UUID newer = UUID.randomUUID();

        assertThat(application.attachCv(newer, later)).isTrue();
        assertThat(application.cvVersionId()).isEqualTo(newer);
        assertThat(application.attachCv(newer, later)).as("same CV").isFalse();

        application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, null, later);
        assertThat(application.attachCv(UUID.randomUUID(), later)).isFalse();
        assertThat(application.cvVersionId()).isEqualTo(newer);
    }
}
