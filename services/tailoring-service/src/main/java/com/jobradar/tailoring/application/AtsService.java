package com.jobradar.tailoring.application;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.port.AtsReportStore;
import com.jobradar.tailoring.application.port.PostingCatalog;
import com.jobradar.tailoring.application.port.ProfileDirectory;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.ats.AtsResult;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.cv.CvComposer;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * {@code GET /ats/{postingId}}: how each of the user's base CVs, unchanged, covers a posting. Scores
 * are cached in {@code ats_report} for {@link TailoringSettings#atsCacheTtl()} (every tailoring run
 * refreshes them too), so opening a posting twice costs no calls to profile or ingestion. A profile
 * edit shows up once the cache expires.
 */
public class AtsService {

    /** The answer of {@code GET /ats/{postingId}}, best base CV first. */
    public record AtsComparison(UUID postingId, List<BaseCvScore> results) {}

    private final ProfileDirectory profiles;
    private final PostingCatalog postings;
    private final AtsReportStore reports;
    private final AtsScorer scorer;
    private final TailoringSettings settings;
    private final Clock clock;

    public AtsService(ProfileDirectory profiles, PostingCatalog postings, AtsReportStore reports, AtsScorer scorer,
            TailoringSettings settings, Clock clock) {
        this.profiles = profiles;
        this.postings = postings;
        this.reports = reports;
        this.scorer = scorer;
        this.settings = settings;
        this.clock = clock;
    }

    public AtsComparison compare(UUID userId, UUID postingId) {
        Instant now = clock.instant();
        List<BaseCvScore> cached = reports.find(userId, postingId, now.minus(settings.atsCacheTtl()));
        if (!cached.isEmpty()) {
            return new AtsComparison(postingId, sorted(cached));
        }
        Profile profile = profiles.find(userId).orElseThrow(() -> ApiException.notFound("Profile", userId));
        Posting posting = postings.find(postingId).orElseThrow(() -> ApiException.notFound("Posting", postingId));
        return new AtsComparison(postingId, refresh(profile, posting, scorer.keywords(posting.title(),
                posting.description())));
    }

    /** Scores every base CV and replaces the cached rows; best first. */
    public List<BaseCvScore> refresh(Profile profile, Posting posting, PostingKeywords keywords) {
        List<BaseCvScore> scores = sorted(profile.baseCvs().stream().map(cv -> score(profile, cv, keywords)).toList());
        reports.replace(profile.userId(), posting.id(), scores, clock.instant());
        return scores;
    }

    /** A base CV as the user curated it: its own bullets in its own order, the header's headline. */
    BaseCvScore score(Profile profile, BaseCv baseCv, PostingKeywords keywords) {
        String text = CvComposer.plainText(CvComposer.compose(profile, baseCv.bulletIds(), profile.header().headline()));
        AtsResult result = scorer.score(keywords, text);
        return new BaseCvScore(baseCv.id(), baseCv.name(), result.score(), result.matched(),
                limit(result.missing(), settings.maxMissingKeywords()));
    }

    static <T> List<T> limit(List<T> values, int max) {
        return values.size() > max ? List.copyOf(values.subList(0, max)) : values;
    }

    private static List<BaseCvScore> sorted(List<BaseCvScore> scores) {
        return scores.stream().sorted(Comparator.comparingDouble(BaseCvScore::score).reversed()
                .thenComparing(BaseCvScore::name)).toList();
    }
}
