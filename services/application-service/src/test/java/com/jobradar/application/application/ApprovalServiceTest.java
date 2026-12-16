package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailSender.Readiness;
import com.jobradar.application.application.port.ProfileDirectory.ProfileFacts;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.application.view.ApprovalResult;
import com.jobradar.application.application.view.BulkApprovalView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.EmailComposer;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApprovalServiceTest {

    private final World world = new World();

    @Test
    void approvingAnEmailApplicationSendsItOnceWithTheCvAndRecordsEverything() {
        UUID id = world.propose(world.emailPosting("Backend Engineer"));

        ApprovalResult result = world.approvals.approve(USER, id);

        assertThat(result.outcome()).isEqualTo(ApprovalOutcome.SENT);
        Application application = world.applications.rows.get(id);
        assertThat(application.status()).isEqualTo(ApplicationStatus.SENT);
        assertThat(application.sentAt()).isEqualTo(World.NOW);
        assertThat(application.externalMessageId()).isEqualTo("gmail-1");
        assertThat(world.ledger.state(id)).contains(SendLedger.State.SENT);

        assertThat(world.mailer.sent).singleElement().satisfies(email -> {
            assertThat(email.to()).isEqualTo("jobs@acme.example");
            assertThat(email.subject()).isEqualTo("Application: Backend Engineer - Seif Tamer");
            assertThat(email.body()).as("the note the user reviewed").isEqualTo(application.coverNote());
            assertThat(email.hasAttachment()).isTrue();
            assertThat(email.headers()).containsEntry(EmailComposer.APPLICATION_ID_HEADER, id.toString());
        });
        assertThat(world.history.findByApplicationIdOrderByOccurredAtAsc(id))
                .extracting(HistoryEntry::toStatus, HistoryEntry::actor)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(ApplicationStatus.PROPOSED, Actor.USER),
                        org.assertj.core.groups.Tuple.tuple(ApplicationStatus.APPROVED, Actor.USER),
                        org.assertj.core.groups.Tuple.tuple(ApplicationStatus.SENT, Actor.SYSTEM));
        assertThat(world.events(ApplicationApproved.class)).hasSize(1);
        assertThat(world.events(ApplicationSent.class)).singleElement()
                .satisfies(e -> assertThat(e.sentAt()).isEqualTo(World.NOW));
        assertThat(world.events(ApplicationStatusChanged.class)).extracting(ApplicationStatusChanged::to)
                .containsExactly(ApplicationStatus.APPROVED, ApplicationStatus.SENT);
        assertThat(world.followUps.rows.values()).singleElement().extracting(FollowUp::dueAt)
                .isEqualTo(World.NOW.plus(Duration.ofDays(7)));
    }

    @Test
    void approvingAnApplyAssistChannelSendsNothingAndReturnsTheLink() {
        UUID id = world.propose(world.webPosting("Data Engineer"));

        ApprovalResult result = world.approvals.approve(USER, id);

        assertThat(result.outcome()).isEqualTo(ApprovalOutcome.APPROVED);
        assertThat(result.application().status()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(result.application().applyUrl()).isEqualTo("https://boards.greenhouse.io/globex/jobs/2");
        assertThat(world.mailer.sent).isEmpty();
        assertThat(world.ledger.rows).isEmpty();
        assertThat(world.events(ApplicationSent.class)).isEmpty();
    }

    @Nested
    class NeverDoubleSends {

        @Test
        void approvingAgainChangesAndSendsNothing() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.approvals.approve(USER, id);

            ApprovalResult again = world.approvals.approve(USER, id);

            assertThat(again.outcome()).isEqualTo(ApprovalOutcome.UNCHANGED);
            assertThat(world.mailer.sent).hasSize(1);
            assertThat(world.events(ApplicationApproved.class)).hasSize(1);
        }

        @Test
        void aSendInFlightElsewhereIsNotRepeated() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            // Another request claimed the send and is talking to Gmail right now.
            world.ledger.claim(id, USER, "gmail", World.NOW);

            ApprovalResult result = world.approvals.approve(USER, id);

            assertThat(result.outcome()).isEqualTo(ApprovalOutcome.APPROVED);
            assertThat(result.detail()).contains("being sent");
            assertThat(world.mailer.sent).isEmpty();
        }

        @Test
        void anUncertainSendIsNeverRetriedAutomatically() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.mailer.failWith = MailDeliveryException.Kind.UNCERTAIN;

            ApprovalResult first = world.approvals.approve(USER, id);
            world.mailer.failWith = null;
            ApprovalResult retry = world.approvals.approve(USER, id);

            assertThat(first.outcome()).isEqualTo(ApprovalOutcome.SEND_UNCERTAIN);
            assertThat(retry.outcome()).isEqualTo(ApprovalOutcome.SEND_UNCERTAIN);
            assertThat(world.mailer.sent).isEmpty();
            assertThat(world.applications.rows.get(id).status()).isEqualTo(ApplicationStatus.APPROVED);
            assertThat(world.applications.rows.get(id).lastSendError()).contains("check your Sent folder");
        }

        @Test
        void aFailedSendIsRetriedByApprovingAgain() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.mailer.failWith = MailDeliveryException.Kind.FAILED;

            ApprovalResult failed = world.approvals.approve(USER, id);
            world.mailer.failWith = null;
            ApprovalResult retried = world.approvals.approve(USER, id);

            assertThat(failed.outcome()).isEqualTo(ApprovalOutcome.SEND_FAILED);
            assertThat(retried.outcome()).isEqualTo(ApprovalOutcome.SENT);
            assertThat(world.mailer.sent).hasSize(1);
            assertThat(world.ledger.rows.get(id).attempts()).isEqualTo(2);
            assertThat(world.applications.rows.get(id).lastSendError()).isNull();
        }

        @Test
        void aMissingCvPdfFailsSafelyBeforeAnythingIsSent() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.cvs.down = true;

            ApprovalResult result = world.approvals.approve(USER, id);

            assertThat(result.outcome()).isEqualTo(ApprovalOutcome.SEND_FAILED);
            assertThat(world.ledger.state(id)).contains(SendLedger.State.FAILED);
            assertThat(world.mailer.sent).isEmpty();
        }

        @Test
        void maintenanceFinishesASendWhoseStatusUpdateWasLost() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.steps.approve(USER, id,
                    new com.jobradar.application.domain.DailyCap(10, java.time.ZoneId.of("Africa/Cairo")));
            // The email left and the ledger knows, but the process died before the application moved.
            world.ledger.claim(id, USER, "gmail", World.NOW);
            world.ledger.markSent(id, "gmail-9", World.NOW);

            world.maintenance.run();

            assertThat(world.applications.rows.get(id).status()).isEqualTo(ApplicationStatus.SENT);
            assertThat(world.mailer.sent).isEmpty();
        }
    }

    @Nested
    class Guardrails {

        @Test
        void gmailMustBeLinkedBeforeAnEmailApplicationCanBeApproved() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.mailer.readiness = Readiness.NOT_LINKED;

            assertThatThrownBy(() -> world.approvals.approve(USER, id)).isInstanceOf(ApiException.class)
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("gmail-not-linked"));
            assertThat(world.applications.rows.get(id).status()).isEqualTo(ApplicationStatus.PROPOSED);
        }

        @Test
        void anEmailApplicationNeedsATailoredCv() {
            UUID postingId = world.emailPosting("Backend Engineer");
            world.cvVersions.rows.clear();
            UUID id = world.propose(postingId);

            assertThatThrownBy(() -> world.approvals.approve(USER, id))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("cv-required"));
        }

        @Test
        void aWithdrawnApplicationCannotBeApproved() {
            UUID id = world.propose(world.webPosting("Data Engineer"));
            world.statuses.skip(USER, id);

            assertThatThrownBy(() -> world.approvals.approve(USER, id))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("invalid-transition"));
        }

        @Test
        void anotherUsersApplicationIsNotFound() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));

            assertThatThrownBy(() -> world.approvals.approve(World.OTHER_USER, id))
                    .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(404));
            assertThat(world.mailer.sent).isEmpty();
        }

        @Test
        void anUnreachableProfileServiceRefusesRatherThanGuessingTheCap() {
            UUID id = world.propose(world.emailPosting("Backend Engineer"));
            world.profiles.down = true;

            assertThatThrownBy(() -> world.approvals.approve(USER, id))
                    .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(503));
            assertThat(world.applications.rows.get(id).status()).isEqualTo(ApplicationStatus.PROPOSED);
        }
    }

    @Nested
    class DailyCap {

        @Test
        void theApprovalAfterTheCapIsRefusedAndStaysProposed() {
            capAt(2);
            List<UUID> ids = proposeEmails(3);
            world.approvals.approve(USER, ids.get(0));
            world.approvals.approve(USER, ids.get(1));

            assertThatThrownBy(() -> world.approvals.approve(USER, ids.get(2)))
                    .isInstanceOfSatisfying(DailyCapReachedException.class, e -> {
                        assertThat(e.status().value()).isEqualTo(409);
                        assertThat(e.type().toString()).endsWith("daily-cap-reached");
                        assertThat(e.cap()).isEqualTo(2);
                        assertThat(e.used()).isEqualTo(2);
                        assertThat(e.resetsAt()).isEqualTo(Instant.parse("2026-12-16T22:00:00Z"));
                    });
            assertThat(world.applications.rows.get(ids.get(2)).status()).isEqualTo(ApplicationStatus.PROPOSED);
            assertThat(world.mailer.sent).hasSize(2);
        }

        @Test
        void theCountResetsAtCairoMidnightNotUtcMidnight() {
            capAt(1);
            List<UUID> ids = proposeEmails(3);
            world.clock.set(Instant.parse("2026-12-16T21:59:00Z"));   // 23:59 in Cairo
            world.approvals.approve(USER, ids.get(0));

            world.clock.set(Instant.parse("2026-12-16T21:59:59Z"));
            assertThatThrownBy(() -> world.approvals.approve(USER, ids.get(1)))
                    .isInstanceOf(DailyCapReachedException.class);

            world.clock.set(Instant.parse("2026-12-16T22:00:00Z"));   // 00:00 on the 17th in Cairo, still the 16th in UTC
            assertThat(world.approvals.approve(USER, ids.get(1)).outcome()).isEqualTo(ApprovalOutcome.SENT);
            assertThatThrownBy(() -> world.approvals.approve(USER, ids.get(2)))
                    .isInstanceOf(DailyCapReachedException.class);
        }

        @Test
        void theUsersOwnTimeZoneDecidesTheirDay() {
            world.profiles.put(USER, new ProfileFacts("Seif Tamer", "seif@example.com", 1, "Asia/Tokyo"));
            List<UUID> ids = proposeEmails(2);
            world.clock.set(Instant.parse("2026-12-16T14:59:00Z"));   // 23:59 in Tokyo
            world.approvals.approve(USER, ids.get(0));

            world.clock.set(Instant.parse("2026-12-16T15:00:00Z"));   // midnight in Tokyo
            assertThat(world.approvals.approve(USER, ids.get(1)).outcome()).isEqualTo(ApprovalOutcome.SENT);
        }

        @Test
        void applyAssistApprovalsDoNotCount() {
            capAt(1);
            UUID web = world.propose(world.webPosting("Data Engineer"));
            UUID email = world.propose(world.emailPosting("Backend Engineer"));

            world.approvals.approve(USER, web);

            assertThat(world.approvals.approve(USER, email).outcome()).isEqualTo(ApprovalOutcome.SENT);
        }

        @Test
        void retryingAFailedSendDoesNotUseAnotherSlot() {
            capAt(1);
            UUID id = proposeEmails(1).getFirst();
            world.mailer.failWith = MailDeliveryException.Kind.FAILED;
            world.approvals.approve(USER, id);
            world.mailer.failWith = null;

            assertThat(world.approvals.approve(USER, id).outcome()).isEqualTo(ApprovalOutcome.SENT);
        }
    }

    @Nested
    class Bulk {

        @Test
        void eachItemGetsItsOwnResultAndTheCapOnlyStopsEmails() {
            capAt(2);
            List<UUID> emails = proposeEmails(3);
            UUID web = world.propose(world.webPosting("Data Engineer"));
            UUID missing = UUID.randomUUID();

            BulkApprovalView view = world.approvals.approveAll(USER,
                    List.of(emails.get(0), emails.get(1), emails.get(2), web, missing, emails.get(0)));

            assertThat(view.results()).extracting(ApprovalResult::id)
                    .as("duplicates collapse, request order kept")
                    .containsExactly(emails.get(0), emails.get(1), emails.get(2), web, missing);
            assertThat(view.results()).extracting(ApprovalResult::outcome).containsExactly(ApprovalOutcome.SENT,
                    ApprovalOutcome.SENT, ApprovalOutcome.CAP_REACHED, ApprovalOutcome.APPROVED,
                    ApprovalOutcome.NOT_FOUND);
            assertThat(view.results().get(2).problemType().toString()).endsWith("daily-cap-reached");
            assertThat(view.results().get(2).application().status()).isEqualTo(ApplicationStatus.PROPOSED);
            assertThat(view.results().get(4).application()).isNull();
            assertThat(view.approved()).containsExactly(emails.get(0), emails.get(1), web);
            assertThat(view.capReached()).isTrue();
            assertThat(view.dailyCap()).isEqualTo(2);
            assertThat(view.approvedToday()).isEqualTo(2);
            assertThat(world.mailer.sent).hasSize(2);
        }

        @Test
        void oneBlockedItemDoesNotStopTheOthers() {
            List<UUID> emails = proposeEmails(2);
            world.statuses.skip(USER, emails.get(0));

            BulkApprovalView view = world.approvals.approveAll(USER, emails);

            assertThat(view.results()).extracting(ApprovalResult::outcome)
                    .containsExactly(ApprovalOutcome.NOT_APPROVABLE, ApprovalOutcome.SENT);
            assertThat(view.capReached()).isFalse();
        }

        @Test
        void refusesMoreIdsThanTheLimit() {
            List<UUID> ids = java.util.stream.Stream.generate(UUID::randomUUID).limit(51).toList();

            assertThatThrownBy(() -> world.approvals.approveAll(USER, ids))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("too-many-ids"));
        }
    }

    private void capAt(int cap) {
        world.profiles.put(USER, new ProfileFacts("Seif Tamer", "seif@example.com", cap, "Africa/Cairo"));
    }

    private List<UUID> proposeEmails(int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> world.propose(world.emailPosting("Engineer " + i))).toList();
    }
}
