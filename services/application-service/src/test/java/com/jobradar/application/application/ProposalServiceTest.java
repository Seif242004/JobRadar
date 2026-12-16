package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.PostingFacts;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.starter.web.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ProposalServiceTest {

    private final World world = new World();

    @Nested
    class FromCvTailored {

        @Test
        void putsTheTailoredPostingInTheReviewQueueWithTheEmailFromTheCatalog() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID cv = UUID.randomUUID();

            world.proposals.onCvTailored(UUID.randomUUID(), new CvTailored(USER, postingId, cv, 0.87, "cv/key.pdf"));

            Application application = world.applications.findByUserIdAndPostingId(USER, postingId).orElseThrow();
            assertThat(application.status()).isEqualTo(ApplicationStatus.PROPOSED);
            assertThat(application.channel()).isEqualTo(ApplyChannel.EMAIL);
            assertThat(application.target()).isEqualTo("jobs@acme.example");
            assertThat(application.cvVersionId()).isEqualTo(cv);
            assertThat(application.proposedBy()).isEqualTo(ProposedBy.SYSTEM);
            assertThat(application.postingTitle()).isEqualTo("Backend Engineer");
            assertThat(application.companyName()).isEqualTo("Acme");
            assertThat(application.postingSource()).isEqualTo("wuzzuf");
            // The body that will be sent is prefilled, so the user reviews exactly what leaves.
            assertThat(application.coverNote()).contains("Backend Engineer at Acme").contains("Seif Tamer");
            assertThat(world.history.rows).singleElement()
                    .satisfies(e -> assertThat(e.actor()).isEqualTo(Actor.SYSTEM));
            assertThat(world.events(ApplicationProposed.class)).singleElement()
                    .satisfies(e -> assertThat(e.channel()).isEqualTo(ApplyChannel.EMAIL));
            assertThat(world.cvVersions.belongsTo(cv, USER)).isTrue();
            assertThat(world.mailer.sent).as("a proposal never sends").isEmpty();
        }

        @Test
        void aRedeliveredEventIsSkipped() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID eventId = UUID.randomUUID();
            CvTailored event = new CvTailored(USER, postingId, UUID.randomUUID(), 0.8, "k");

            world.proposals.onCvTailored(eventId, event);
            world.proposals.onCvTailored(eventId, event);

            assertThat(world.applications.rows).hasSize(1);
            assertThat(world.events(ApplicationProposed.class)).hasSize(1);
        }

        @Test
        void aNewerCvReplacesTheOneOnAWaitingProposalWithoutASecondApplication() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID newer = UUID.randomUUID();
            world.proposals.onCvTailored(UUID.randomUUID(), new CvTailored(USER, postingId, UUID.randomUUID(), 0.8, "k"));

            world.proposals.onCvTailored(UUID.randomUUID(), new CvTailored(USER, postingId, newer, 0.9, "k2"));

            assertThat(world.applications.rows.values()).singleElement()
                    .satisfies(a -> assertThat(a.cvVersionId()).isEqualTo(newer));
        }

        @Test
        void closedOrMissingPostingsAreNotProposed() {
            UUID closed = UUID.randomUUID();
            world.postings.put(new PostingFacts(closed, "Old", "Acme", "s", ApplyChannel.EMAIL, null, "jobs@acme.example",
                    Instant.parse("2026-12-01T00:00:00Z")));

            world.proposals.onCvTailored(UUID.randomUUID(), new CvTailored(USER, closed, UUID.randomUUID(), 0.8, "k"));
            world.proposals.onCvTailored(UUID.randomUUID(),
                    new CvTailored(USER, UUID.randomUUID(), UUID.randomUUID(), 0.8, "k"));

            assertThat(world.applications.rows).isEmpty();
        }

        @Test
        void anUnavailableCatalogFailsTheRecordSoItIsRetried() {
            UUID postingId = world.emailPosting("Backend Engineer");
            world.postings.down = true;

            assertThatThrownBy(() -> world.proposals.onCvTailored(UUID.randomUUID(),
                    new CvTailored(USER, postingId, UUID.randomUUID(), 0.8, "k")))
                    .isInstanceOf(DownstreamException.class);
        }

        @Test
        void anEmailPostingWithoutAnAddressBecomesAnApplyAssistProposal() {
            UUID postingId = UUID.randomUUID();
            world.postings.put(new PostingFacts(postingId, "QA", "Initech", "linkedin", ApplyChannel.EMAIL,
                    "https://initech.example/apply", null, null));

            world.proposals.onCvTailored(UUID.randomUUID(), new CvTailored(USER, postingId, UUID.randomUUID(), 0.8, "k"));

            Application application = world.applications.rows.values().iterator().next();
            assertThat(application.channel()).isEqualTo(ApplyChannel.UNKNOWN);
            assertThat(application.target()).isEqualTo("https://initech.example/apply");
            assertThat(application.coverNote()).as("nothing to send, no template").isNull();
        }
    }

    @Nested
    class FromTheUser {

        @Test
        void attachesTheLatestCvTailoredForThePosting() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID expected = world.cvVersions.latestFor(USER, postingId).orElseThrow();

            ApplicationView view = world.proposals.propose(USER, new ProposalCommand(postingId, null, null,
                    "My own note"), ProposedBy.USER);

            assertThat(view.cvVersionId()).isEqualTo(expected);
            assertThat(view.coverNote()).isEqualTo("My own note");
            assertThat(view.proposedBy()).isEqualTo(ProposedBy.USER);
            assertThat(view.status()).isEqualTo(ApplicationStatus.PROPOSED);
        }

        @Test
        void aSecondProposalForThePostingIsAConflict() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID first = world.propose(postingId);

            assertThatThrownBy(() -> world.propose(postingId))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("already-proposed"));
            world.approvals.approve(USER, first);
            assertThatThrownBy(() -> world.propose(postingId))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("application-exists"));
        }

        @Test
        void onlyTheUsersOwnCvVersionsCanBeAttached() {
            UUID postingId = world.emailPosting("Backend Engineer");
            UUID someoneElses = UUID.randomUUID();
            world.cvVersions.record(someoneElses, World.OTHER_USER, postingId, 0.5, World.NOW);

            assertThatThrownBy(() -> world.proposals.propose(USER, new ProposalCommand(postingId, someoneElses, null,
                    null), ProposedBy.USER))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("unknown-cv-version"));
        }

        @Test
        void askingForEmailOnAPostingWithoutAnAddressIsABadRequest() {
            UUID postingId = world.webPosting("Data Engineer");

            assertThatThrownBy(() -> world.proposals.propose(USER, new ProposalCommand(postingId, null,
                    ApplyChannel.EMAIL, null), ProposedBy.USER))
                    .satisfies(e -> assertThat(((ApiException) e).type().toString()).endsWith("no-email-target"));
        }

        @Test
        void anUnknownPostingIsNotFoundAndAnUnavailableCatalogIs503() {
            assertThatThrownBy(() -> world.propose(UUID.randomUUID()))
                    .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(404));
            world.postings.down = true;
            assertThatThrownBy(() -> world.propose(UUID.randomUUID()))
                    .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(503));
        }

        @Test
        void theAgentsProposalsAreLabelled() {
            UUID postingId = world.webPosting("Data Engineer");

            ApplicationView view = world.proposals.propose(USER, new ProposalCommand(postingId, null, null, null),
                    ProposedBy.AGENT);

            assertThat(view.proposedBy()).isEqualTo(ProposedBy.AGENT);
            assertThat(world.history.rows.getFirst().note()).isEqualTo("proposed by the agent");
        }
    }
}
