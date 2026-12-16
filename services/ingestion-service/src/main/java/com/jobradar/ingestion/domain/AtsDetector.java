package com.jobradar.ingestion.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the ATS behind a careers page or job link by the board links and embeds every ATS leaves.
 * Works on any text: a URL on its own, or the HTML of a page.
 */
public final class AtsDetector {

    /** First path segments of ATS hosts that are not board tokens. */
    private static final Set<String> NOT_A_TOKEN = Set.of("api", "embed", "j", "js", "v1", "www", "apply", "jobs", "help", "app", "careers");

    private record Rule(String atsType, Pattern pattern, Function<MatchResult, String> token) {}

    /** Checked in order; the first match wins. */
    private static final List<Rule> RULES = List.of(
            new Rule("greenhouse", Pattern.compile("greenhouse\\.io/embed/job_board(?:/js)?\\?for=([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("greenhouse", Pattern.compile("(?:job-)?boards(?:\\.eu)?\\.greenhouse\\.io/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("greenhouse", Pattern.compile("boards-api\\.greenhouse\\.io/v1/boards/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("ashby", Pattern.compile("jobs\\.ashbyhq\\.com/([A-Za-z0-9_.-]+)"), m -> m.group(1)),
            new Rule("ashby", Pattern.compile("api\\.ashbyhq\\.com/posting-api/job-board/([A-Za-z0-9_.-]+)"), m -> m.group(1)),
            new Rule("lever", Pattern.compile("jobs(?:\\.eu)?\\.lever\\.co/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("lever", Pattern.compile("api(?:\\.eu)?\\.lever\\.co/v0/postings/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("workable", Pattern.compile("apply\\.workable\\.com/api/v1/widget/accounts/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("workable", Pattern.compile("apply\\.workable\\.com/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("workable", Pattern.compile("(?<![A-Za-z0-9.-])([a-z0-9-]+)\\.workable\\.com"), m -> m.group(1)),
            new Rule("smartrecruiters", Pattern.compile("(?:jobs|careers)\\.smartrecruiters\\.com/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("smartrecruiters", Pattern.compile("api\\.smartrecruiters\\.com/v1/companies/([A-Za-z0-9_-]+)"), m -> m.group(1)),
            new Rule("recruitee", Pattern.compile("(?<![A-Za-z0-9.-])([a-z0-9-]+)\\.recruitee\\.com"), m -> m.group(1)),
            new Rule("breezy", Pattern.compile("(?<![A-Za-z0-9.-])([a-z0-9-]+)\\.breezy\\.hr"), m -> m.group(1)),
            new Rule("personio", Pattern.compile("(?<![A-Za-z0-9.-])([a-z0-9-]+)\\.jobs\\.personio\\.(?:de|com)"), m -> m.group(1)),
            // Workday needs host and site, so both are kept.
            new Rule("workday",
                    Pattern.compile("([a-z0-9-]+\\.wd\\d+\\.myworkdayjobs\\.com)/(?:[a-z]{2}-[A-Z]{2}/)?([A-Za-z0-9_-]+)"),
                    m -> m.group(1) + "/" + m.group(2)));

    private static final Pattern GREENHOUSE_JOB = Pattern.compile(
            "^https?://(?:job-)?boards(?:\\.eu)?\\.greenhouse\\.io/([A-Za-z0-9_-]+)/jobs/(\\d+)");
    private static final Pattern LEVER_JOB = Pattern.compile(
            "^https?://jobs(?:\\.eu)?\\.lever\\.co/([A-Za-z0-9_-]+)/([0-9a-f-]{36})");
    private static final Pattern ASHBY_JOB = Pattern.compile(
            "^https?://jobs\\.ashbyhq\\.com/([A-Za-z0-9_.-]+)/([0-9a-f-]{36})");
    private static final Pattern WORKABLE_JOB = Pattern.compile(
            "^https?://apply\\.workable\\.com/([A-Za-z0-9_-]+)/j/([A-Za-z0-9]{6,12})");

    private AtsDetector() {}

    /** The first ATS board referenced in {@code text}; empty when there is none. */
    public static Optional<AtsBoard> detect(String text) {
        if (text == null) {
            return Optional.empty();
        }
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(text);
            while (matcher.find()) {
                if (!NOT_A_TOKEN.contains(matcher.group(1))) {
                    return Optional.of(new AtsBoard(rule.atsType(), rule.token().apply(matcher)));
                }
            }
        }
        return Optional.empty();
    }

    /** The ATS job a public job URL points at, for the ATSs whose API can read a single job. */
    public static Optional<AtsJobRef> detectJob(String url) {
        if (url == null) {
            return Optional.empty();
        }
        String trimmed = url.strip();
        record JobRule(String type, Pattern pattern) {}
        for (JobRule rule : List.of(new JobRule("greenhouse", GREENHOUSE_JOB), new JobRule("lever", LEVER_JOB),
                new JobRule("ashby", ASHBY_JOB), new JobRule("workable", WORKABLE_JOB))) {
            Matcher matcher = rule.pattern().matcher(trimmed);
            if (matcher.find() && !NOT_A_TOKEN.contains(matcher.group(1))) {
                return Optional.of(new AtsJobRef(rule.type(), matcher.group(1), matcher.group(2)));
            }
        }
        return Optional.empty();
    }
}
