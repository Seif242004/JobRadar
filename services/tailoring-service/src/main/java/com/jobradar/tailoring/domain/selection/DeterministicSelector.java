package com.jobradar.tailoring.domain.selection;

import com.jobradar.tailoring.domain.ats.Keyword;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.text.Tokens;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The selector that needs no model: used when the LLM is unavailable, out of budget, or its answer was
 * rejected twice. Same input, same CV, at no cost.
 *
 * <p>Each selectable bullet gets a relevance score:
 * <pre>
 *   3 × skills of the posting it names  (from its text, skills and tags, via the dictionary)
 * + 1 × other posting keywords it contains
 * + 0.5 × the user's priority (1–5)
 * + recency: up to 2 for a job or project that ended this year or is ongoing, −0.5 per year before
 * + 2 when the chosen base CV contains it (the user's own curation for this kind of role)
 * </pre>
 * Ties keep profile order. The ranking then goes through the {@link BulletBalancer}, and every
 * remaining bullet follows, so the page-fit step can fill the page.
 */
public final class DeterministicSelector {

    static final double SKILL_WEIGHT = 3.0;
    static final double TERM_WEIGHT = 1.0;
    static final double PRIORITY_WEIGHT = 0.5;
    static final double MAX_RECENCY = 2.0;
    static final double RECENCY_DECAY_PER_YEAR = 0.5;
    static final double BASE_CV_BONUS = 2.0;

    private static final Pattern YEAR = Pattern.compile("(?<!\\d)((?:19|20)\\d{2})(?!\\d)");
    private static final Pattern ONGOING = Pattern.compile("(?i)\\b(present|current|now|ongoing|today)\\b");

    private final SkillDictionary skills;
    private final BulletBalancer balancer;

    public DeterministicSelector(SkillDictionary skills, BulletBalancer balancer) {
        this.skills = skills;
        this.balancer = balancer;
    }

    /** All selectable bullets, most relevant first, balanced; the page-fit step trims from the end. */
    public List<UUID> rank(Profile profile, PostingKeywords keywords, Optional<BaseCv> baseCv, int currentYear) {
        Set<UUID> inBaseCv = baseCv.map(cv -> Set.copyOf(cv.bulletIds())).orElse(Set.of());
        List<UUID> ranked = profile.selectableBullets().stream()
                .sorted(Comparator.comparingDouble((ProfileBullet b) -> -score(b, profile, keywords, inBaseCv, currentYear))
                        .thenComparingInt(ProfileBullet::position))
                .map(ProfileBullet::id)
                .toList();
        return BulletBalancer.withRemainder(balancer.balance(ranked, profile), profile);
    }

    double score(ProfileBullet bullet, Profile profile, PostingKeywords keywords, Set<UUID> inBaseCv, int currentYear) {
        Set<SkillDictionary.Skill> named = new HashSet<>(skills.findIn(bullet.text()));
        for (String label : concat(bullet.skills(), bullet.tags())) {
            skills.lookup(label).ifPresent(named::add);
        }
        Set<String> tokens = new HashSet<>(Tokens.of(bullet.text()));
        concat(bullet.skills(), bullet.tags()).forEach(label -> tokens.addAll(Tokens.of(label)));

        double score = 0;
        for (Keyword keyword : keywords.keywords()) {
            if (keyword.kind() == Keyword.Kind.SKILL) {
                score += named.contains(keyword.skill()) ? SKILL_WEIGHT : 0;
            } else if (tokens.containsAll(keyword.tokens())) {
                score += TERM_WEIGHT;
            }
        }
        score += PRIORITY_WEIGHT * bullet.priority();
        score += recency(bullet, profile, currentYear);
        score += inBaseCv.contains(bullet.id()) ? BASE_CV_BONUS : 0;
        return score;
    }

    /** From the group's printed dates ("Jun 2024 – Present", "2022–2023"); unknown dates give nothing. */
    static double recency(ProfileBullet bullet, Profile profile, int currentYear) {
        String dates = profile.header().group(bullet.group()).map(g -> g.dates()).orElse(null);
        OptionalInt end = endYear(dates, currentYear);
        if (end.isEmpty()) {
            return 0;
        }
        double years = Math.max(0, currentYear - end.getAsInt());
        return Math.max(0, MAX_RECENCY - RECENCY_DECAY_PER_YEAR * years);
    }

    static OptionalInt endYear(String dates, int currentYear) {
        if (dates == null || dates.isBlank()) {
            return OptionalInt.empty();
        }
        if (ONGOING.matcher(dates).find()) {
            return OptionalInt.of(currentYear);
        }
        Matcher m = YEAR.matcher(dates);
        int last = -1;
        while (m.find()) {
            last = Integer.parseInt(m.group(1));
        }
        return last < 0 ? OptionalInt.empty() : OptionalInt.of(last);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }
}
