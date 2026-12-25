package com.jobradar.ingestion.domain;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.support.Postings;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ListingFingerprintTests {

    private static final Instant MONDAY = Instant.parse("2026-11-09T08:00:00Z");

    private static String of(RawPosting raw) {
        return ListingFingerprint.of(Postings.preparer().prepare(raw));
    }

    private static RawPosting job(String title, Instant postedAt) {
        return raw("greenhouse", "gitlab:1", "GitLab", title, "https://job-boards.greenhouse.io/gitlab/jobs/1", postedAt);
    }

    @Test
    void theSameListingHasTheSameShortFingerprint() {
        assertThat(of(job("Backend Engineer", MONDAY))).isEqualTo(of(job("Backend Engineer", MONDAY))).hasSize(32);
    }

    @Test
    void aChangedFieldChangesIt() {
        assertThat(of(job("Backend Engineer", MONDAY))).isNotEqualTo(of(job("Frontend Engineer", MONDAY)));
        assertThat(of(Postings.withDeadline(job("Backend Engineer", MONDAY), MONDAY)))
                .isNotEqualTo(of(job("Backend Engineer", MONDAY)));
    }

    @Test
    void aReDatedListingIsTheSameButADateWhereNoneWasIsNew() {
        assertThat(of(job("Backend Engineer", MONDAY.plusSeconds(86_400)))).isEqualTo(of(job("Backend Engineer", MONDAY)));
        assertThat(of(job("Backend Engineer", null))).isNotEqualTo(of(job("Backend Engineer", MONDAY)));
    }
}
