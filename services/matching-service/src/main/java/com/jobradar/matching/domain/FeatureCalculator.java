package com.jobradar.matching.domain;

import static com.jobradar.matching.domain.Words.containsWord;
import static com.jobradar.matching.domain.Words.lower;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Builds the ranker's feature vector for one (user, posting). Pure: every input is passed in. */
public final class FeatureCalculator {

    private static final java.util.regex.Pattern REMOTE = java.util.regex.Pattern.compile("remote|anywhere|worldwide");

    private FeatureCalculator() {}

    /**
     * @param embeddingFit 0 to 100, or null when no embedding fit exists
     * @param sourcePrior  the configured prior of the posting's source
     */
    public static Features compute(PostingSnapshot posting, MatchingPreferences user, List<String> watchlist,
            List<NearBullet> nearest, Double embeddingFit, double sourcePrior, Instant now) {
        double best = nearest.stream().mapToDouble(NearBullet::similarity).max().orElse(0);
        return new Features(
                embeddingFit == null ? 0 : embeddingFit / 100.0,
                best,
                titleRoleMatch(posting.title(), user.roles()),
                levelMatch(posting, user),
                locationMatch(posting, user),
                watchlisted(posting.companyName(), watchlist) ? 1 : 0,
                sourcePrior,
                posting.age(now).toMillis() / 3_600_000.0,
                posting.descriptionLength(),
                null);
    }

    /** Best share of a role's words that appear in the title as whole words. */
    static double titleRoleMatch(String title, List<String> roles) {
        String lowerTitle = lower(title);
        double best = 0;
        for (String role : roles) {
            List<String> words = Arrays.stream(lower(role).split("[^\\p{L}\\p{N}+#.]+"))
                    .filter(w -> w.length() > 1)
                    .toList();
            if (words.isEmpty()) {
                continue;
            }
            long found = words.stream().filter(w -> containsWord(lowerTitle, w)).count();
            best = Math.max(best, (double) found / words.size());
        }
        return best;
    }

    static double levelMatch(PostingSnapshot posting, MatchingPreferences user) {
        if (user.levels().isEmpty()) {
            return 1;
        }
        Set<String> wanted = user.levels().stream().map(EligibilityFilter::canonicalLevel)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<String> offered = postingLevels(posting);
        if (offered.isEmpty()) {
            return 0.5;
        }
        return offered.stream().anyMatch(wanted::contains) ? 1 : 0;
    }

    /** The structured level when ingestion gave one, otherwise what the text says. */
    private static Set<String> postingLevels(PostingSnapshot posting) {
        String structured = EligibilityFilter.canonicalLevel(posting.level());
        if (structured != null) {
            return Set.of(structured);
        }
        EnumSet<PostingLevel> fromText = PostingLevel.of(posting.title(), posting.description());
        return fromText.stream()
                .map(l -> l == PostingLevel.STUDENT || l == PostingLevel.NON_GRADUATE ? "INTERN" : "JUNIOR")
                .collect(Collectors.toSet());
    }

    static double locationMatch(PostingSnapshot posting, MatchingPreferences user) {
        String location = lower(posting.location());
        boolean inCity = user.cities().stream().map(Words::lower)
                .anyMatch(city -> !city.isBlank() && location.contains(city));
        if (inCity) {
            return 1;
        }
        boolean remote = "REMOTE".equals(upper(posting.remotePolicy())) || REMOTE.matcher(location).find();
        return remote ? 0.75 : 0.5;
    }

    static boolean watchlisted(String companyName, List<String> watchlist) {
        String company = normalizeCompany(companyName);
        return !company.isEmpty() && watchlist.stream().map(FeatureCalculator::normalizeCompany)
                .anyMatch(company::equals);
    }

    /** "Acme, Inc." and "acme inc" are the same company. */
    private static String normalizeCompany(String name) {
        return lower(name).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private static String upper(String value) {
        return value == null ? "" : value.toUpperCase(Locale.ROOT);
    }
}
