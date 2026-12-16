package com.jobradar.application.domain.stats;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Pure computation of the outcome analytics from history-derived facts. */
public final class OutcomeCalculator {

    static final String NONE = "none";

    private OutcomeCalculator() {}

    /**
     * @param weeks           how many weeks (Monday-based, in {@code zone}) the weekly series covers, current included
     * @param interviewWindow an interview counts when it came at most this long after sending
     */
    public static OutcomeStats compute(List<ApplicationOutcome> outcomes, Instant now, ZoneId zone, int weeks,
            Duration interviewWindow) {
        Map<ApplicationStatus, Long> byStatus = new EnumMap<>(ApplicationStatus.class);
        outcomes.forEach(o -> byStatus.merge(o.status(), 1L, Long::sum));

        List<ApplicationOutcome> sent = outcomes.stream().filter(ApplicationOutcome::wasSent).toList();
        long responses = sent.stream().filter(ApplicationOutcome::responded).count();
        long interviews = sent.stream().filter(o -> interviewedWithin(o, interviewWindow)).count();

        return new OutcomeStats(byStatus, weekly(sent, now, zone, weeks), sent.size(), responses,
                ratio(responses, sent.size()), interviews, ratio(interviews, sent.size()),
                (int) interviewWindow.toDays(),
                breakdown(sent, ApplicationOutcome::source, interviewWindow),
                breakdown(sent, o -> o.cvVersionId() == null ? null : o.cvVersionId().toString(), interviewWindow));
    }

    static boolean interviewedWithin(ApplicationOutcome outcome, Duration window) {
        return outcome.firstInterviewAt() != null && outcome.sentAt() != null
                && !outcome.firstInterviewAt().isAfter(outcome.sentAt().plus(window));
    }

    private static List<WeekBucket> weekly(List<ApplicationOutcome> sent, Instant now, ZoneId zone, int weeks) {
        LocalDate currentWeek = monday(now, zone);
        Map<LocalDate, long[]> buckets = new LinkedHashMap<>();
        for (int i = weeks - 1; i >= 0; i--) {
            buckets.put(currentWeek.minusWeeks(i), new long[2]);
        }
        for (ApplicationOutcome o : sent) {
            long[] bucket = buckets.get(monday(o.sentAt(), zone));
            if (bucket != null) {
                bucket[0]++;
                if (o.responded()) {
                    bucket[1]++;
                }
            }
        }
        List<WeekBucket> out = new ArrayList<>();
        buckets.forEach((week, counts) -> out.add(new WeekBucket(week, counts[0], counts[1])));
        return out;
    }

    private static LocalDate monday(Instant instant, ZoneId zone) {
        return instant.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static List<Breakdown> breakdown(List<ApplicationOutcome> sent, Function<ApplicationOutcome, String> key,
            Duration window) {
        Map<String, List<ApplicationOutcome>> groups = new LinkedHashMap<>();
        for (ApplicationOutcome o : sent) {
            String k = key.apply(o);
            groups.computeIfAbsent(k == null || k.isBlank() ? NONE : k, x -> new ArrayList<>()).add(o);
        }
        return groups.entrySet().stream()
                .map(e -> {
                    long total = e.getValue().size();
                    long answered = e.getValue().stream().filter(ApplicationOutcome::responded).count();
                    long interviews = e.getValue().stream().filter(o -> interviewedWithin(o, window)).count();
                    return new Breakdown(e.getKey(), total, answered, interviews, ratio(answered, total));
                })
                .sorted(Comparator.comparingLong(Breakdown::sent).reversed().thenComparing(Breakdown::key))
                .toList();
    }

    private static double ratio(long part, long whole) {
        return whole == 0 ? 0.0 : Math.round(part * 1000.0 / whole) / 1000.0;
    }
}
