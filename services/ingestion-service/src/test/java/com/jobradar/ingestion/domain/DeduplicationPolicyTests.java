package com.jobradar.ingestion.domain;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.support.Postings;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeduplicationPolicyTests {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    private final PostingPreparer preparer = Postings.preparer();
    private final DeduplicationPolicy policy = new DeduplicationPolicy(Duration.ofDays(14));

    private Posting stored(RawPosting raw, Instant firstSeen) {
        return Posting.create(UUID.randomUUID(), preparer.prepare(raw), raw.source() + ":x", null, firstSeen, null);
    }

    @Test
    void theSameApplyUrlFromAnotherSourceIsADuplicate() {
        Posting greenhouse = stored(raw("greenhouse", "gitlab:1", "GitLab", "Backend Engineer",
                "https://job-boards.greenhouse.io/gitlab/jobs/1"), NOW.minus(Duration.ofDays(40)));
        PreparedPosting fromAlert = preparer.prepare(raw("gmail", "linkedin:9", "GitLab Inc", "Software Engineer, Backend",
                "https://job-boards.greenhouse.io/gitlab/jobs/1?utm_source=linkedin"));

        // A URL match has no time window: the same link is the same job however old.
        assertThat(policy.findDuplicate(fromAlert, List.of(greenhouse), NOW)).contains(greenhouse);
    }

    @Test
    void theSameCompanyTitleAndLocationWithinFourteenDaysIsADuplicate() {
        Posting first = stored(raw("workable", "acme:A1", "Acme", "Backend Engineer", "https://apply.workable.com/acme/j/A1"),
                NOW.minus(Duration.ofDays(13)));
        PreparedPosting other = preparer.prepare(raw("himalayas", "h-7", "ACME Ltd.", "backend engineer",
                "https://himalayas.app/companies/acme/jobs/backend-engineer"));

        assertThat(policy.findDuplicate(other, List.of(first), NOW)).contains(first);
    }

    @Test
    void theSameContentOlderThanFourteenDaysIsANewPosting() {
        Posting old = stored(raw("workable", "acme:A1", "Acme", "Backend Engineer", "https://apply.workable.com/acme/j/A1"),
                NOW.minus(Duration.ofDays(15)));
        PreparedPosting reposted = preparer.prepare(raw("himalayas", "h-7", "Acme", "Backend Engineer",
                "https://himalayas.app/companies/acme/jobs/backend-engineer"));

        assertThat(policy.findDuplicate(reposted, List.of(old), NOW)).isEmpty();
    }

    @Test
    void theSameSourceAndExternalIdIsAnUpdateNotADuplicate() {
        Posting self = stored(raw("greenhouse", "gitlab:1", "GitLab", "Backend Engineer",
                "https://job-boards.greenhouse.io/gitlab/jobs/1"), NOW.minus(Duration.ofDays(1)));
        PreparedPosting again = preparer.prepare(raw("greenhouse", "gitlab:1", "GitLab", "Backend Engineer",
                "https://job-boards.greenhouse.io/gitlab/jobs/1"));

        assertThat(policy.findDuplicate(again, List.of(self), NOW)).isEmpty();
    }

    @Test
    void theEarliestSeenMatchIsKept() {
        Posting later = stored(raw("lever", "bosta:2", "Acme", "Backend Engineer", "https://jobs.lever.co/acme/2"),
                NOW.minus(Duration.ofDays(2)));
        Posting earliest = stored(raw("ashby", "acme:3", "Acme", "Backend Engineer", "https://jobs.ashbyhq.com/acme/3"),
                NOW.minus(Duration.ofDays(5)));
        PreparedPosting incoming = preparer.prepare(raw("himalayas", "h-1", "Acme", "Backend Engineer", "https://x.com/1"));

        assertThat(policy.findDuplicate(incoming, List.of(later, earliest), NOW)).contains(earliest);
    }

    @Test
    void differentJobsAtTheSameCompanyAreNotDuplicates() {
        Posting backend = stored(raw("greenhouse", "acme:1", "Acme", "Backend Engineer", "https://acme.com/jobs/1"),
                NOW.minus(Duration.ofDays(1)));
        PreparedPosting frontend = preparer.prepare(raw("lever", "acme:2", "Acme", "Frontend Engineer", "https://acme.com/jobs/2"));

        assertThat(policy.findDuplicate(frontend, List.of(backend), NOW)).isEmpty();
    }

    @Test
    void mergingKeepsTheCanonicalIdentityAndTakesWhatItLacks() {
        RawPosting thin = new RawPosting("gmail", "linkedin:9", "Acme", "Backend Engineer", null, null, null, null,
                "https://www.linkedin.com/jobs/view/9", null, NOW.minus(Duration.ofDays(1)), null);
        Posting canonical = stored(thin, NOW.minus(Duration.ofDays(3)));
        RawPosting rich = Postings.withDeadline(raw("greenhouse", "acme:1", "Acme", "Backend Engineer",
                "https://acme.com/jobs/1", NOW.minus(Duration.ofDays(4))), NOW.plus(Duration.ofDays(20)));

        Posting merged = policy.merge(canonical, preparer.prepare(rich), NOW);

        assertThat(merged.id()).isEqualTo(canonical.id());
        assertThat(merged.source()).isEqualTo("gmail");
        assertThat(merged.firstSeenAt()).isEqualTo(canonical.firstSeenAt());
        assertThat(merged.lastSeenAt()).isEqualTo(NOW);
        assertThat(merged.description()).isEqualTo(Postings.DESCRIPTION);
        assertThat(merged.location()).isEqualTo("Cairo, Egypt");
        assertThat(merged.deadline()).isEqualTo(NOW.plus(Duration.ofDays(20)));
        assertThat(merged.postedAt()).isEqualTo(NOW.minus(Duration.ofDays(4)));
        assertThat(merged.applyUrl()).isEqualTo(canonical.applyUrl());
    }

    @Test
    void mergingKeepsTheCanonicalDescriptionUnlessTheOtherIsMuchRicher() {
        Posting canonical = stored(raw("greenhouse", "acme:1", "Acme", "Backend Engineer", "https://acme.com/jobs/1"),
                NOW.minus(Duration.ofDays(1)));
        RawPosting slightlyLonger = raw("lever", "acme:2", "Acme", "Backend Engineer", "https://acme.com/jobs/2")
                .withDescription(Postings.DESCRIPTION + " Hybrid.");

        assertThat(policy.merge(canonical, preparer.prepare(slightlyLonger), NOW).description()).isEqualTo(Postings.DESCRIPTION);
    }
}
