package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.ingestion.domain.AtsBoard;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Postings;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IngestionServiceTests {

    private final Pipeline p = new Pipeline();
    private final SourceDefinition gitlab = Sources.board("greenhouse", "gitlab", "GitLab");

    private RawPosting gitlabJob(String id, String title) {
        return raw("greenhouse", "gitlab:" + id, "GitLab", title, "https://job-boards.greenhouse.io/gitlab/jobs/" + id);
    }

    @Test
    void aNewPostingIsStoredAndPublishedAsIngested() {
        BatchResult result = p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));

        assertThat(result.created()).isEqualTo(1);
        Posting stored = p.postings.all().getFirst();
        assertThat(stored.sourceKey()).isEqualTo("greenhouse:gitlab");
        assertThat(stored.firstSeenAt()).isEqualTo(p.clock.instant());
        assertThat(stored.companyId()).isNotNull();
        assertThat(p.companies.ats.get("gitlab")).isEqualTo(new AtsBoard("greenhouse", "gitlab"));

        PostingIngested event = p.events.of(PostingIngested.class).getFirst();
        assertThat(event.postingId()).isEqualTo(stored.id());
        assertThat(event.source()).isEqualTo("greenhouse");
        assertThat(event.title()).isEqualTo("Backend Engineer");
        assertThat(event.freshness()).isEqualTo(Freshness.HOT);
    }

    @Test
    void aPostingPublishedLongAgoIsBacklog() {
        RawPosting old = raw("greenhouse", "gitlab:1", "GitLab", "Backend Engineer",
                "https://job-boards.greenhouse.io/gitlab/jobs/1", p.clock.instant().minus(Duration.ofHours(3)));

        p.ingestion.ingest(gitlab, List.of(old));

        assertThat(p.events.of(PostingIngested.class).getFirst().freshness()).isEqualTo(Freshness.BACKLOG);
    }

    @Test
    void aManualPostingIsAlwaysHot() {
        RawPosting old = raw("manual", "url:abc", "GitLab", "Backend Engineer", "https://acme.com/jobs/1",
                p.clock.instant().minus(Duration.ofDays(3)));
        UUID user = UUID.randomUUID();

        IngestOutcome outcome = p.ingestion.ingestOne(null, old, user, true);

        assertThat(outcome.kind()).isEqualTo(IngestOutcome.Kind.CREATED);
        assertThat(p.events.of(PostingIngested.class).getFirst().freshness()).isEqualTo(Freshness.HOT);
        assertThat(p.postings.get(outcome.postingId()).submittedBy()).isEqualTo(user);
    }

    @Test
    void readingTheSamePostingAgainUpdatesItWithoutAnEvent() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.events.clear();
        p.clock.advance(Duration.ofHours(1));

        BatchResult again = p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));

        assertThat(again.unchanged()).isEqualTo(1);
        assertThat(p.events.events).isEmpty();
        assertThat(p.postings.all()).singleElement()
                .satisfies(posting -> assertThat(posting.lastSeenAt()).isEqualTo(p.clock.instant()));
    }

    @Test
    void anUnchangedListingIsMarkedSeenWithoutReadingOrWritingThePosting() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer"), gitlabJob("2", "Data Engineer")));
        p.clock.advance(Duration.ofHours(1));
        p.postings.recordMissedRun("greenhouse:gitlab", p.clock.instant(), 2);
        p.postings.fullReads = 0;
        p.postings.fullWrites = 0;

        BatchResult again = p.ingestion.ingest(gitlab,
                List.of(gitlabJob("1", "Backend Engineer"), gitlabJob("2", "Senior Data Engineer")));

        assertThat(again.unchanged()).isEqualTo(1);
        assertThat(again.updated()).isEqualTo(1);
        // Only the changed one is read and written in full.
        assertThat(p.postings.fullReads).isEqualTo(1);
        assertThat(p.postings.fullWrites).isEqualTo(1);
        assertThat(p.postings.all()).allSatisfy(posting -> {
            assertThat(posting.lastSeenAt()).isEqualTo(p.clock.instant());
            assertThat(posting.missedRuns()).isZero();
        });
    }

    @Test
    void aPostingStoredBeforeFingerprintsIsReadOnceMoreAndThenLeftAlone() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.postings.recordListing(p.postings.all().getFirst().id(), null);
        p.postings.fullReads = 0;

        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        assertThat(p.postings.fullReads).isEqualTo(1);

        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        assertThat(p.postings.fullReads).isEqualTo(1);
    }

    @Test
    void anUnchangedDuplicateKeepsItsPostingSeenWithoutLookingForDuplicatesAgain() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        SourceDefinition himalayas = Sources.of("himalayas:egypt", "himalayas", java.util.Map.of());
        RawPosting elsewhere = raw("himalayas", "h-1", "GitLab Inc.", "Backend Engineer", "https://himalayas.app/x/1");
        assertThat(p.ingestion.ingest(himalayas, List.of(elsewhere)).duplicates()).isEqualTo(1);
        p.events.clear();
        p.clock.advance(Duration.ofHours(1));
        p.postings.fullWrites = 0;

        BatchResult again = p.ingestion.ingest(himalayas, List.of(elsewhere));

        assertThat(again.unchanged()).isEqualTo(1);
        assertThat(p.postings.fullWrites).isZero();
        assertThat(p.events.events).isEmpty();
        assertThat(p.postings.all()).singleElement()
                .satisfies(posting -> assertThat(posting.lastSeenAt()).isEqualTo(p.clock.instant()));
    }

    @Test
    void anUnchangedListingOfAClosedPostingOpensItAgain() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.postings.close(p.postings.all().getFirst().id(), p.clock.instant(), PostingCloser.DISAPPEARED);
        p.events.clear();

        BatchResult again = p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));

        assertThat(again.updated()).isEqualTo(1);
        assertThat(p.postings.all().getFirst().open()).isTrue();
        assertThat(p.events.of(PostingUpdated.class).getFirst().fields()).containsExactly("closedAt");
    }

    @Test
    void aJobWhosePageSaysClosedStaysClosedWhileASearchStillListsItTheSameWay() {
        SourceDefinition search = Sources.of("jsearch:egypt", "jsearch", java.util.Map.of());
        RawPosting job = raw("jsearch", "1", "Acme", "Backend Engineer", "https://acme.example/jobs/1");
        p.ingestion.ingest(search, List.of(job), false);
        p.closer.closeLinkClosed(p.postings.all().getFirst().id());
        p.events.clear();
        p.postings.fullReads = 0;
        p.postings.fullWrites = 0;

        BatchResult again = p.ingestion.ingest(search, List.of(job), false);

        assertThat(again.unchanged()).isEqualTo(1);
        assertThat(p.postings.all()).singleElement().satisfies(posting -> assertThat(posting.open()).isFalse());
        assertThat(p.postings.fullReads + p.postings.fullWrites).isZero();
        assertThat(p.events.events).isEmpty();

        // A change to the listing is news: the job is read and opened again.
        p.ingestion.ingest(search, List.of(Postings.withTitle(job, "Senior Backend Engineer")), false);
        assertThat(p.postings.all().getFirst().open()).isTrue();
    }

    @Test
    void aJobTwoSearchesListIsNotReadAgainEachTimeTheyTakeTurns() {
        RawPosting job = raw("workable", "1", "Acme", "Backend Engineer", "https://acme.example/jobs/1");
        SourceDefinition all = Sources.of("workable:egypt", "workable", java.util.Map.of());
        SourceDefinition tech = Sources.of("workable:egypt-tech", "workable", java.util.Map.of());
        p.ingestion.ingest(all, List.of(job), false);
        p.postings.fullReads = 0;
        p.postings.fullWrites = 0;
        p.clock.advance(Duration.ofHours(1));

        p.ingestion.ingest(tech, List.of(job), false);
        p.ingestion.ingest(all, List.of(job), false);

        assertThat(p.postings.fullReads + p.postings.fullWrites).isZero();
        assertThat(p.postings.all()).singleElement()
                .satisfies(posting -> assertThat(posting.lastSeenAt()).isEqualTo(p.clock.instant()));
    }

    @Test
    void aBoardUnderANewKeyTakesItsPostingsOver() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        SourceDefinition renamed = Sources.of("greenhouse:gitlab-new", "greenhouse", java.util.Map.of("boardToken", "gitlab"));

        p.ingestion.ingest(renamed, List.of(gitlabJob("1", "Backend Engineer")));

        assertThat(p.postings.all().getFirst().sourceKey()).isEqualTo("greenhouse:gitlab-new");
    }

    @Test
    void aMaterialChangeIsPublishedAsUpdatedWithTheChangedFields() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.events.clear();

        BatchResult again = p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Senior Backend Engineer")));

        assertThat(again.updated()).isEqualTo(1);
        PostingUpdated event = p.events.of(PostingUpdated.class).getFirst();
        assertThat(event.fields()).containsExactly("title", "level");
        assertThat(p.events.of(PostingIngested.class)).isEmpty();
    }

    @Test
    void theSameApplyUrlFromAnotherSourceIsMergedIntoTheEarliestPosting() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        Posting canonical = p.postings.all().getFirst();
        p.events.clear();
        p.clock.advance(Duration.ofDays(30));
        RawPosting fromAlert = new RawPosting("gmail", "linkedin:77", "GitLab", "Backend Engineer (Remote)", "Remote",
                null, null, null, "https://job-boards.greenhouse.io/gitlab/jobs/1?utm_source=linkedin", null, null, null);

        BatchResult result = p.ingestion.ingest(Sources.of("gmail:alerts", "gmail", java.util.Map.of()), List.of(fromAlert));

        assertThat(result.duplicates()).isEqualTo(1);
        assertThat(p.postings.all()).singleElement().satisfies(posting -> {
            assertThat(posting.id()).isEqualTo(canonical.id());
            assertThat(posting.firstSeenAt()).isEqualTo(canonical.firstSeenAt());
            assertThat(posting.lastSeenAt()).isEqualTo(p.clock.instant());
        });
        assertThat(p.events.of(PostingIngested.class)).isEmpty();
    }

    @Test
    void theSameCompanyTitleAndLocationWithinTheWindowIsADuplicate() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.clock.advance(Duration.ofDays(10));
        RawPosting elsewhere = raw("himalayas", "h-1", "GitLab Inc.", "Backend Engineer", "https://himalayas.app/x/1");

        IngestOutcome outcome = p.ingestion.ingestOne(Sources.of("himalayas:egypt", "himalayas", java.util.Map.of()),
                elsewhere, null, false);

        assertThat(outcome.kind()).isEqualTo(IngestOutcome.Kind.DUPLICATE);
        assertThat(p.postings.all()).hasSize(1);
    }

    @Test
    void theSameContentAfterTheWindowIsANewPosting() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.clock.advance(Duration.ofDays(15));
        RawPosting reposted = raw("himalayas", "h-1", "GitLab", "Backend Engineer", "https://himalayas.app/x/1");

        IngestOutcome outcome = p.ingestion.ingestOne(null, reposted, null, false);

        assertThat(outcome.kind()).isEqualTo(IngestOutcome.Kind.CREATED);
        assertThat(p.postings.all()).hasSize(2);
    }

    @Test
    void aMergedDuplicateThatEnrichesTheCanonicalPublishesUpdated() {
        RawPosting thin = new RawPosting("gmail", "linkedin:1", "GitLab", "Backend Engineer", "Cairo, Egypt", null, null,
                null, "https://www.linkedin.com/jobs/view/1", null, null, null);
        p.ingestion.ingestOne(null, thin, null, false);
        p.events.clear();

        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));

        assertThat(p.events.of(PostingUpdated.class)).singleElement()
                .satisfies(e -> assertThat(e.fields()).contains("description"));
        assertThat(p.postings.all().getFirst().description()).isEqualTo(Postings.DESCRIPTION);
    }

    @Test
    void aRelistedPostingPastItsDeadlineStaysClosed() {
        RawPosting job = Postings.withDeadline(gitlabJob("1", "Backend Engineer"), p.clock.instant().plus(Duration.ofDays(1)));
        p.ingestion.ingest(gitlab, List.of(job));
        p.clock.advance(Duration.ofDays(2));
        p.closer.closePastDeadline();
        p.events.clear();

        p.ingestion.ingest(gitlab, List.of(job));

        Posting posting = p.postings.all().getFirst();
        assertThat(posting.open()).isFalse();
        assertThat(posting.closeReason()).isEqualTo(IngestionService.DEADLINE_PASSED);
        assertThat(p.events.events).isEmpty();
    }

    @Test
    void oneBadPostingDoesNotStopTheBatch() {
        BatchResult result = p.ingestion.ingest(gitlab, List.of(Postings.withTitle(gitlabJob("1", "x"), null),
                gitlabJob("2", "Backend Engineer")));

        assertThat(result.errors()).isEqualTo(1);
        assertThat(result.created()).isEqualTo(1);
        assertThat(result.firstError()).startsWith("gitlab:1");
    }

    @Test
    void aSharedHrMailboxIsNotADuplicate() {
        RawPosting accountant = new RawPosting("manual", "text:1", "Nile Co", "Accountant", "Cairo", null,
                Postings.DESCRIPTION, null, "mailto:hr@nile.com", null, null, null);
        RawPosting driver = new RawPosting("manual", "text:2", "Nile Co", "Driver", "Cairo", null,
                Postings.DESCRIPTION, null, "mailto:hr@nile.com", null, null, null);

        p.ingestion.ingestOne(null, accountant, null, false);
        IngestOutcome second = p.ingestion.ingestOne(null, driver, null, false);

        assertThat(second.kind()).isEqualTo(IngestOutcome.Kind.CREATED);
        assertThat(p.postings.all()).hasSize(2);
    }

    @Test
    void postingsOfOneEmployerShareTheCompanyRow() {
        p.ingestion.ingest(gitlab, List.of(gitlabJob("1", "Backend Engineer")));
        p.ingestion.ingestOne(null, raw("himalayas", "h-9", "GitLab Inc.", "Designer", "https://himalayas.app/x/9"), null,
                false);

        assertThat(p.postings.all()).extracting(Posting::companyId).doesNotContainNull().containsOnly(
                p.postings.all().getFirst().companyId());
    }
}
