package com.jobradar.application.domain.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.application.domain.Samples;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OutcomeCalculatorTest {

    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");   // Wednesday
    private static final Duration WINDOW = Duration.ofDays(21);
    private static final UUID CV_A = UUID.randomUUID();

    @Test
    void outcomesComeFromTheHistoryNotTheCurrentStatus() {
        // Interviewed, then rejected: still counts as a response and as an interview.
        ApplicationOutcome outcome = outcome("wuzzuf", CV_A, NOW.minus(Duration.ofDays(10)),
                List.of(ApplicationStatus.INTERVIEW, ApplicationStatus.REJECTED), Duration.ofDays(5));

        assertThat(outcome.status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(outcome.responded()).isTrue();
        assertThat(outcome.firstInterviewAt()).isEqualTo(NOW.minus(Duration.ofDays(5)));
    }

    @Test
    void computesRatesWindowAndBreakdowns() {
        List<ApplicationOutcome> outcomes = List.of(
                // Interview 5 days after sending: inside the 21-day window.
                outcome("wuzzuf", CV_A, NOW.minus(Duration.ofDays(10)), List.of(ApplicationStatus.INTERVIEW),
                        Duration.ofDays(5)),
                // Interview 30 days after sending: a response, but outside the window.
                outcome("wuzzuf", CV_A, NOW.minus(Duration.ofDays(40)), List.of(ApplicationStatus.REPLIED,
                        ApplicationStatus.INTERVIEW), Duration.ofDays(30)),
                // Sent, no answer.
                outcome("greenhouse", null, NOW.minus(Duration.ofDays(2)), List.of(), Duration.ZERO),
                // Ghosted is not a response.
                outcome("greenhouse", CV_A, NOW.minus(Duration.ofDays(30)), List.of(ApplicationStatus.GHOSTED),
                        Duration.ofDays(22)),
                // Never sent: counted by status only.
                proposal());

        OutcomeStats stats = OutcomeCalculator.compute(outcomes, NOW, CAIRO, 8, WINDOW);

        assertThat(stats.sent()).isEqualTo(4);
        assertThat(stats.responses()).isEqualTo(2);
        assertThat(stats.responseRate()).isEqualTo(0.5);
        assertThat(stats.interviewsWithinWindow()).isEqualTo(1);
        assertThat(stats.interviewRate()).isEqualTo(0.25);
        assertThat(stats.windowDays()).isEqualTo(21);
        assertThat(stats.byStatus()).containsEntry(ApplicationStatus.PROPOSED, 1L)
                .containsEntry(ApplicationStatus.INTERVIEW, 2L).containsEntry(ApplicationStatus.SENT, 1L)
                .containsEntry(ApplicationStatus.GHOSTED, 1L);

        assertThat(stats.bySource()).extracting(Breakdown::key).containsExactly("greenhouse", "wuzzuf");
        Breakdown wuzzuf = stats.bySource().get(1);
        assertThat(wuzzuf.sent()).isEqualTo(2);
        assertThat(wuzzuf.responses()).isEqualTo(2);
        assertThat(wuzzuf.interviewsWithinWindow()).isEqualTo(1);
        assertThat(wuzzuf.responseRate()).isEqualTo(1.0);

        assertThat(stats.byCvVersion()).extracting(Breakdown::key).containsExactly(CV_A.toString(), "none");
        assertThat(stats.byCvVersion().getFirst().sent()).isEqualTo(3);
    }

    @Test
    void weeksStartOnMondayInCairoAndCoverTheRequestedSpan() {
        List<ApplicationOutcome> outcomes = List.of(
                // Monday 2026-12-14 00:30 Cairo = Sunday 22:30 UTC: belongs to the current week.
                outcome("s", null, Instant.parse("2026-12-13T22:30:00Z"), List.of(ApplicationStatus.REPLIED),
                        Duration.ofDays(1)),
                outcome("s", null, Instant.parse("2026-12-13T21:30:00Z"), List.of(), Duration.ZERO),
                // Older than the 8 weeks shown: ignored in the series.
                outcome("s", null, NOW.minus(Duration.ofDays(120)), List.of(), Duration.ZERO));

        List<WeekBucket> weekly = OutcomeCalculator.compute(outcomes, NOW, CAIRO, 8, WINDOW).weekly();

        assertThat(weekly).hasSize(8);
        assertThat(weekly.getLast()).isEqualTo(new WeekBucket(LocalDate.parse("2026-12-14"), 1, 1));
        assertThat(weekly.get(6)).isEqualTo(new WeekBucket(LocalDate.parse("2026-12-07"), 1, 0));
        assertThat(weekly.getFirst().weekStart()).isEqualTo(LocalDate.parse("2026-10-26"));
    }

    @Test
    void emptyHistoryGivesZeroRatesNotNaN() {
        OutcomeStats stats = OutcomeCalculator.compute(List.of(), NOW, CAIRO, 4, WINDOW);

        assertThat(stats.responseRate()).isZero();
        assertThat(stats.interviewRate()).isZero();
        assertThat(stats.weekly()).hasSize(4).allMatch(w -> w.applications() == 0);
    }

    /** An application sent at {@code sentAt} whose history then reached {@code later}, starting {@code after} sending. */
    private static ApplicationOutcome outcome(String source, UUID cv, Instant sentAt, List<ApplicationStatus> later,
            Duration after) {
        var posting = new com.jobradar.application.domain.PostingFacts(UUID.randomUUID(), "t", "c", source,
                com.jobradar.contracts.events.ApplyChannel.EMAIL, null, "jobs@acme.example", null);
        Application application = Application.propose(Samples.USER, posting, cv,
                com.jobradar.contracts.events.ApplyChannel.EMAIL, "jobs@acme.example", null,
                com.jobradar.application.domain.ProposedBy.USER, sentAt.minusSeconds(60));
        List<HistoryEntry> history = new ArrayList<>();
        history.add(application.creationEntry(Actor.USER, null));
        history.add(application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, null, sentAt.minusSeconds(30)));
        history.add(application.markSent("m", sentAt));
        Instant at = sentAt.plus(after);
        for (ApplicationStatus status : later) {
            history.add(application.transitionTo(status, Actor.USER, null, at));
            at = at.plusSeconds(60);
        }
        return ApplicationOutcome.of(application, history);
    }

    private static ApplicationOutcome proposal() {
        Application application = Samples.emailApplication();
        return ApplicationOutcome.of(application, List.of(application.creationEntry(Actor.SYSTEM, null)));
    }
}
