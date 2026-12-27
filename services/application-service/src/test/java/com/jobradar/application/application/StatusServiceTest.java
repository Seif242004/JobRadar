package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.DueFollowUpView;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class StatusServiceTest {

    private final World world = new World();

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus.class, names = {"PROPOSED", "APPROVED"})
    void approvalOnlyHappensThroughTheApproveEndpoint(ApplicationStatus status) {
        UUID id = world.propose(world.webPosting("Data Engineer"));

        assertThatThrownBy(() -> world.statuses.change(USER, id, status, null))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("use-approve"));
    }

    @Test
    void recordsOutcomesWithTheUsersNoteAndClosesTheFollowUp() {
        UUID id = sent();

        ApplicationView view = world.statuses.change(USER, id, ApplicationStatus.INTERVIEW, "Call on Monday");

        assertThat(view.status()).isEqualTo(ApplicationStatus.INTERVIEW);
        assertThat(world.history.rows.getLast().note()).isEqualTo("Call on Monday");
        assertThat(world.followUps.rows.values()).singleElement()
                .satisfies(f -> assertThat(f.status()).isEqualTo(FollowUpStatus.CANCELLED));
        assertThat(world.events(ApplicationStatusChanged.class).getLast().from()).isEqualTo(ApplicationStatus.SENT);
    }

    @Test
    void anImpossibleChangeIsAConflict() {
        UUID id = world.propose(world.webPosting("Data Engineer"));

        assertThatThrownBy(() -> world.statuses.change(USER, id, ApplicationStatus.OFFER, null))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("invalid-transition"));
    }

    @Test
    void sentIsTheSystemsToSetExceptToConfirmAnUncertainSend() {
        UUID id = world.propose(world.emailPosting("Backend Engineer"));
        assertThatThrownBy(() -> world.statuses.change(USER, id, ApplicationStatus.SENT, null))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("system-status"));

        world.mailer.failWith = MailDeliveryException.Kind.UNCERTAIN;
        world.approvals.approve(USER, id);
        ApplicationView confirmed = world.statuses.change(USER, id, ApplicationStatus.SENT, "it is in my Sent folder");

        assertThat(confirmed.status()).isEqualTo(ApplicationStatus.SENT);
        assertThat(world.ledger.state(id)).contains(SendLedger.State.SENT);
    }

    @Test
    void ghostedOnlyAfterTheGhostPeriod() {
        UUID id = sent();
        world.clock.advance(Duration.ofDays(20));
        assertThatThrownBy(() -> world.statuses.change(USER, id, ApplicationStatus.GHOSTED, null))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("too-early-to-ghost"));

        world.clock.advance(Duration.ofDays(1));
        assertThat(world.statuses.change(USER, id, ApplicationStatus.GHOSTED, null).status())
                .isEqualTo(ApplicationStatus.GHOSTED);
    }

    @Test
    void anApprovedEmailWhoseSendIsUnderWayCannotBeWithdrawn() {
        UUID id = world.propose(world.emailPosting("Backend Engineer"));
        world.steps.approve(USER, id, new com.jobradar.application.domain.DailyCap(10, java.time.ZoneId.of("UTC")));
        world.ledger.claim(id, USER, "gmail", World.NOW);

        assertThatThrownBy(() -> world.statuses.change(USER, id, ApplicationStatus.WITHDRAWN, null))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("send-in-progress"));
    }

    @Test
    void skippingAProposalWithdrawsItWithTheSkippedNote() {
        UUID id = world.propose(world.webPosting("Data Engineer"));

        assertThat(world.statuses.skip(USER, id).status()).isEqualTo(ApplicationStatus.WITHDRAWN);
        assertThat(world.history.rows.getLast().note()).isEqualTo(StatusService.SKIPPED);
        assertThatThrownBy(() -> world.statuses.skip(USER, id)).isInstanceOf(ApiException.class);
    }

    @Test
    void theCoverNoteIsEditableWhileProposedOnly() {
        UUID id = world.propose(world.emailPosting("Backend Engineer"));
        assertThat(world.statuses.editCoverNote(USER, id, "Shorter note").coverNote()).isEqualTo("Shorter note");

        world.approvals.approve(USER, id);
        assertThatThrownBy(() -> world.statuses.editCoverNote(USER, id, "too late"))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("not-editable"));
    }

    @Test
    void followUpsBecomeDueAWeekAfterSendingAndSuggestGhostedAfterThreeWeeks() {
        UUID id = sent();
        world.clock.advance(Duration.ofDays(6));
        world.maintenance.run();
        assertThat(world.queries.dueFollowUps(USER)).isEmpty();

        world.clock.advance(Duration.ofDays(1));
        world.maintenance.run();
        List<DueFollowUpView> due = world.queries.dueFollowUps(USER);
        assertThat(due).singleElement().satisfies(d -> {
            assertThat(d.applicationId()).isEqualTo(id);
            assertThat(d.daysSinceSent()).isEqualTo(7);
            assertThat(d.ghostSuggested()).isFalse();
        });

        world.clock.advance(Duration.ofDays(14));
        assertThat(world.queries.dueFollowUps(USER)).singleElement().satisfies(d -> {
            assertThat(d.ghostSuggested()).isTrue();
            assertThat(d.suggestedStatus()).isEqualTo(ApplicationStatus.GHOSTED);
        });
        assertThat(world.applications.rows.get(id).status()).as("only suggested").isEqualTo(ApplicationStatus.SENT);

        world.followUpService.complete(USER, due.getFirst().id());
        assertThat(world.queries.dueFollowUps(USER)).isEmpty();
    }

    @Test
    void aSnoozedFollowUpComesBackLater() {
        sent();
        world.clock.advance(Duration.ofDays(7));
        world.maintenance.run();
        UUID followUp = world.queries.dueFollowUps(USER).getFirst().id();

        world.followUpService.snooze(USER, followUp, 3);
        world.maintenance.run();
        assertThat(world.queries.dueFollowUps(USER)).isEmpty();

        world.clock.advance(Duration.ofDays(3));
        world.maintenance.run();
        assertThat(world.queries.dueFollowUps(USER)).singleElement().satisfies(d -> assertThat(d.id()).isEqualTo(followUp));
    }

    @Test
    void anApplicationWrittenDownLaterTakesItsRealDay() {
        UUID posting = world.webPosting("Data Engineer");
        UUID id = world.manualApply.recordApplied(USER, posting, null).application().id();
        Instant now = world.clock.instant();
        LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(10);

        ApplicationView view = world.statuses.appliedOn(USER, id, day);

        assertThat(view.sentAt()).isEqualTo(day.atTime(12, 0).toInstant(ZoneOffset.UTC));
        assertThat(view.updatedAt()).isEqualTo(view.sentAt());
        assertThat(world.queries.get(USER, id).history()).extracting(h -> h.to())
                .containsExactly(ApplicationStatus.PROPOSED, ApplicationStatus.APPLIED_MANUALLY);
        assertThat(world.queries.dueFollowUps(USER)).as("ten days without an answer").hasSize(1);

        world.statuses.change(USER, id, ApplicationStatus.REPLIED, null);
        assertThatThrownBy(() -> world.statuses.appliedOn(USER, id, day.plusDays(20))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> world.statuses.appliedOn(USER, sent(), day))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("no-date-to-correct"));
    }

    @Test
    void followingUpSetsTheNextReminderUntilSomeoneAnswers() {
        UUID id = sent();
        for (int round = 1; round <= FollowUpService.MAX_ROUNDS; round++) {
            world.clock.advance(Duration.ofDays(7));
            world.maintenance.run();
            assertThat(world.queries.dueFollowUps(USER)).as("round " + round).hasSize(1);
            world.followUpService.complete(USER, world.queries.dueFollowUps(USER).getFirst().id());
        }
        world.clock.advance(Duration.ofDays(30));
        world.maintenance.run();
        assertThat(world.queries.dueFollowUps(USER)).as("then it is left alone").isEmpty();
        assertThat(world.applications.rows.get(id).status()).isEqualTo(ApplicationStatus.SENT);
    }

    @Test
    void aWrongStageIsTakenBackAsIfItNeverHappened() {
        UUID id = sent();
        var before = world.queries.get(USER, id);
        world.clock.advance(Duration.ofDays(2));
        world.statuses.change(USER, id, ApplicationStatus.REJECTED, null);

        ApplicationView view = world.statuses.undo(USER, id);

        assertThat(view.status()).isEqualTo(ApplicationStatus.SENT);
        assertThat(view.updatedAt()).as("the stage is as old as it was").isEqualTo(before.application().updatedAt());
        assertThat(view.sentAt()).isEqualTo(before.application().sentAt());
        assertThat(world.queries.get(USER, id).history()).isEqualTo(before.history());
        assertThat(world.followUps.rows.values()).singleElement()
                .satisfies(f -> assertThat(f.status()).isEqualTo(FollowUpStatus.SCHEDULED));
        assertThat(world.events(ApplicationStatusChanged.class).getLast().to()).isEqualTo(ApplicationStatus.SENT);
        // The email itself cannot come back.
        assertThatThrownBy(() -> world.statuses.undo(USER, id))
                .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("nothing-to-undo"));
    }

    @Test
    void appliedByMistakeGoesBackToTheQueueWithoutAReminder() {
        UUID id = world.propose(world.webPosting("Data Engineer"));
        world.clock.advance(Duration.ofMinutes(1));
        world.statuses.change(USER, id, ApplicationStatus.APPLIED_MANUALLY, null);

        ApplicationView view = world.statuses.undo(USER, id);

        assertThat(view.status()).isEqualTo(ApplicationStatus.PROPOSED);
        assertThat(view.sentAt()).isNull();
        assertThat(world.followUps.rows.values()).noneMatch(f -> f.isOpen());
        assertThatThrownBy(() -> world.statuses.undo(USER, id)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> world.statuses.undo(World.OTHER_USER, id)).isInstanceOf(ApiException.class);
    }

    @Test
    void notesAndTheInterviewTimeStayAtEveryStageAndLeaveTheStagesAgeAlone() {
        UUID id = sent();
        var sentView = world.queries.get(USER, id).application();
        world.clock.advance(Duration.ofDays(1));
        var at = world.clock.instant().plus(Duration.ofDays(4));

        world.statuses.writeNotes(USER, id, "  Ask about the team  ");
        world.statuses.planInterview(USER, id, at);

        var view = world.queries.get(USER, id).application();
        assertThat(view.notes()).isEqualTo("Ask about the team");
        assertThat(view.interviewAt()).isEqualTo(at);
        assertThat(view.updatedAt()).isEqualTo(sentView.updatedAt());
        assertThat(world.statuses.writeNotes(USER, id, " ").notes()).isNull();
        assertThat(world.statuses.planInterview(USER, id, null).interviewAt()).isNull();
    }

    @Test
    void theDetailShowsTheHistoryInOrder() {
        UUID id = sent();

        var detail = world.queries.get(USER, id);

        assertThat(detail.history()).extracting(h -> h.to()).containsExactly(ApplicationStatus.PROPOSED,
                ApplicationStatus.APPROVED, ApplicationStatus.SENT);
        assertThat(detail.application().sendState()).isEqualTo("SENT");
        assertThat(detail.followUps()).hasSize(1);
    }

    @Test
    void listsNewestFirstWithAStableCursor() {
        // UUIDv7 ids sort by creation time; within one millisecond their order is random, so the expected
        // order is simply the ids sorted descending.
        List<UUID> expected = java.util.stream.IntStream.range(0, 5)
                .mapToObj(i -> world.propose(world.webPosting("Job " + i)))
                .sorted(java.util.Comparator.reverseOrder()).toList();

        var first = world.queries.list(USER, ApplicationStatus.PROPOSED, null, 2);
        var second = world.queries.list(USER, ApplicationStatus.PROPOSED, first.nextCursor(), 2);
        var last = world.queries.list(USER, null, second.nextCursor(), 2);

        assertThat(first.items()).extracting(ApplicationView::id).containsExactly(expected.get(0), expected.get(1));
        assertThat(second.items()).extracting(ApplicationView::id).containsExactly(expected.get(2), expected.get(3));
        assertThat(last.items()).extracting(ApplicationView::id).containsExactly(expected.get(4));
        assertThat(last.nextCursor()).isNull();
        assertThat(world.queries.list(World.OTHER_USER, null, null, 10).items()).isEmpty();
        assertThatThrownBy(() -> world.queries.list(USER, null, "not-a-cursor!", 2)).isInstanceOf(ApiException.class);
    }

    private UUID sent() {
        UUID id = world.propose(world.emailPosting("Backend Engineer"));
        world.approvals.approve(USER, id);
        return id;
    }
}
