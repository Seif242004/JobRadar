package com.jobradar.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.notification.domain.NotificationTexts.BatchItem;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class NotificationTextsTest {

    static final UUID POSTING = UUID.randomUUID();
    static final PostingInfo INFO = new PostingInfo(POSTING, "Backend Intern", "Acme", "Cairo");

    @Test
    void applyNowSaysWhyAndLinksToThePosting() {
        NotificationDraft d = NotificationTexts.applyNow(POSTING, INFO, 91.4, 78.6, 12);

        assertThat(d.kind()).isEqualTo(NotificationKind.APPLY_NOW);
        assertThat(d.title()).isEqualTo("Apply now: Backend Intern at Acme");
        assertThat(d.body()).isEqualTo("Fit 91 · posted 12 minutes ago. Your tailored CV is ready (ATS keywords 79%).");
        assertThat(d.link()).isEqualTo("/postings/" + POSTING);
        assertThat(d.dedupeKey()).isEqualTo("APPLY_NOW:" + POSTING);
    }

    @Test
    void aMissingPostingStillReads() {
        assertThat(NotificationTexts.hotMatch(POSTING, null, null, 0).title()).isEqualTo("New top match: a new posting");
        assertThat(new PostingInfo(POSTING, "Engineer", " ", null).headline()).isEqualTo("Engineer");
    }

    @Test
    void ageIsHumanReadable() {
        assertThat(NotificationTexts.age(0)).isEqualTo("just now");
        assertThat(NotificationTexts.age(1)).isEqualTo("1 minute ago");
        assertThat(NotificationTexts.age(59)).isEqualTo("59 minutes ago");
        assertThat(NotificationTexts.age(60)).isEqualTo("1 hour ago");
        assertThat(NotificationTexts.age(3 * 24 * 60)).isEqualTo("3 days ago");
    }

    @Test
    void aWarmBatchListsTheBestFiveAndCountsTheRest() {
        List<BatchItem> items = IntStream.range(0, 7)
                .mapToObj(i -> new BatchItem(UUID.randomUUID(), new PostingInfo(null, "Job " + i, "Co", null), 70.0 + i))
                .toList();

        NotificationDraft d = NotificationTexts.warmBatch(items, "2026-12-16T09:00:00Z");

        assertThat(d.title()).isEqualTo("7 new matches");
        assertThat(d.body().lines()).hasSize(6);
        assertThat(d.body()).endsWith("…and 2 more.");
        assertThat(d.link()).isEqualTo("/matches?band=ALL");
        assertThatThrownBy(() -> NotificationTexts.warmBatch(List.of(), "k")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theDigestOnlyMentionsWhatHappened() {
        NotificationDraft d = NotificationTexts.digest(new DigestSummary(2, 1, 0, 1), LocalDate.of(2026, 12, 16));

        assertThat(d.title()).isEqualTo("Your morning digest · Wed 16 Dec");
        assertThat(d.body()).isEqualTo("2 new top matches and 1 other new match since yesterday\n1 follow-up due");
        assertThat(d.dedupeKey()).isEqualTo("DIGEST:2026-12-16");
        assertThat(NotificationTexts.digest(new DigestSummary(0, 0, 3, 0), LocalDate.of(2026, 12, 16)).link())
                .isEqualTo("/applications");
    }

    @Test
    void onlyChangesTheUserDidNotCauseAreAnnounced() {
        assertThat(NotificationTexts.statusChanged(UUID.randomUUID(), POSTING, INFO, ApplicationStatus.INTERVIEW))
                .hasValueSatisfying(d -> {
                    assertThat(d.kind()).isEqualTo(NotificationKind.REPLY);
                    assertThat(d.title()).isEqualTo("Interview invitation: Backend Intern at Acme");
                });
        assertThat(NotificationTexts.statusChanged(UUID.randomUUID(), POSTING, INFO, ApplicationStatus.REJECTED))
                .hasValueSatisfying(d -> assertThat(d.kind()).isEqualTo(NotificationKind.STATUS_CHANGED));
        assertThat(NotificationTexts.statusChanged(UUID.randomUUID(), POSTING, INFO, ApplicationStatus.WITHDRAWN))
                .isEmpty();
        assertThat(NotificationTexts.statusChanged(UUID.randomUUID(), POSTING, INFO, ApplicationStatus.APPROVED))
                .isEmpty();
    }

    @Test
    void longTitlesAreCutAndLinksStayInsideTheApp() {
        String longTitle = "x".repeat(300);
        assertThat(new NotificationDraft(NotificationKind.MATCH, longTitle, null, "/", null, null).title())
                .hasSize(NotificationDraft.MAX_TITLE).endsWith("…");
        assertThatThrownBy(() -> new NotificationDraft(NotificationKind.MATCH, "t", null, "https://evil.example", null,
                null)).isInstanceOf(IllegalArgumentException.class);
    }
}
