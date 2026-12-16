package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.LlmBulletSelector.Outcome;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.PdfTextReader;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.ats.AtsResult;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.selection.BaseCvChooser;
import com.jobradar.tailoring.domain.selection.BulletBalancer;
import com.jobradar.tailoring.domain.selection.DeterministicSelector;
import com.jobradar.tailoring.domain.selection.HeadlineOptions;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One tailoring run, from profile and posting to a stored one-page PDF:
 *
 * <ol>
 *   <li>keywords from the posting; ATS scores of every base CV (cached for {@code GET /ats});</li>
 *   <li>the base CV: the one asked for, else the best matching track's, else the best scoring;</li>
 *   <li>bullet IDs from the LLM, validated by the no-invention validator (one retry), else from the
 *       deterministic selector;</li>
 *   <li>balance the ranking into a CV's usual shape, render, and drop the lowest-ranked bullet until
 *       the PDF is one page;</li>
 *   <li>ATS score of the PDF's text layer as a parser reads it; store the PDF.</li>
 * </ol>
 *
 * <p>No-invention guarantee: the CV's text is assembled by {@code CvComposer} from the profile's
 * header and bullets only. The model contributes an order of IDs, which are checked against the
 * profile, and at most the choice of one of the user's own headline lines. Nothing the model writes is
 * printed, so a CV cannot contain a skill, employer or number the user did not write.
 */
public class TailoringPipeline {

    private static final Logger log = LoggerFactory.getLogger(TailoringPipeline.class);

    private final AtsScorer scorer;
    private final AtsService ats;
    private final LlmBulletSelector llm;
    private final DeterministicSelector fallback;
    private final BulletBalancer balancer;
    private final PageFitter fitter;
    private final PdfTextReader pdfText;
    private final CvStorage storage;
    private final TailoringSettings settings;
    private final Clock clock;

    public TailoringPipeline(AtsScorer scorer, AtsService ats, LlmBulletSelector llm, DeterministicSelector fallback,
            BulletBalancer balancer, PageFitter fitter, PdfTextReader pdfText, CvStorage storage,
            TailoringSettings settings, Clock clock) {
        this.scorer = scorer;
        this.ats = ats;
        this.llm = llm;
        this.fallback = fallback;
        this.balancer = balancer;
        this.fitter = fitter;
        this.pdfText = pdfText;
        this.storage = storage;
        this.settings = settings;
        this.clock = clock;
    }

    /** @param baseCvId the base CV the user asked for (already checked to be theirs), or empty to choose one */
    public TailoredCv tailor(UUID cvVersionId, Profile profile, Posting posting, Optional<UUID> baseCvId) {
        PostingKeywords keywords = scorer.keywords(posting.title(), posting.description());

        Map<UUID, Double> baseScores = new HashMap<>();
        ats.refresh(profile, posting, keywords).forEach(s -> baseScores.put(s.baseCvId(), s.score()));
        Optional<BaseCv> baseCv = baseCvId.flatMap(profile::baseCv)
                .or(() -> BaseCvChooser.choose(profile, posting, cv -> baseScores.getOrDefault(cv.id(), 0.0)));

        HeadlineOptions headlines = HeadlineOptions.of(profile);
        String defaultHeadline = headlines.defaultOption().map(HeadlineOptions.Option::text).orElse(null);
        List<UUID> ranked;
        String headline;
        SelectionMethod method;
        String model = null;
        String fallbackReason = null;
        switch (llm.select(profile, posting, keywords, baseCv, headlines)) {
            case Outcome.Chosen chosen -> {
                ranked = balancer.balance(chosen.bulletIds(), profile);
                headline = chosen.headline().map(HeadlineOptions.Option::text).orElse(defaultHeadline);
                method = SelectionMethod.LLM;
                model = chosen.model();
            }
            case Outcome.Unusable unusable -> {
                ranked = fallback.rank(profile, keywords, baseCv, LocalDate.now(clock.withZone(ZoneOffset.UTC)).getYear());
                headline = defaultHeadline;
                method = SelectionMethod.FALLBACK;
                fallbackReason = unusable.reason();
            }
        }

        PageFitter.Fitted fitted = fitter.fit(profile, ranked, headline);
        AtsResult result = scorer.score(keywords, pdfText.text(fitted.pdf().bytes()));
        AtsResult kept = new AtsResult(result.score(), result.keywordCoverage(), result.matched(),
                AtsService.limit(result.missing(), settings.maxMissingKeywords()), result.sectionsMissing());

        String key = CvKeys.pdf(profile.userId(), cvVersionId);
        storage.put(key, fitted.pdf().bytes());
        log.info("Tailored cvVersion={} user={} posting={} method={} bullets={} dropped={} ats={} renderer={}",
                cvVersionId, profile.userId(), posting.id(), method, fitted.bulletIds().size(), fitted.dropped(),
                kept.score(), fitted.pdf().renderer());
        return new TailoredCv(baseCv.map(BaseCv::id).orElse(null), fitted.bulletIds(), fitted.document().headline(),
                kept, key, fitted.pdf().pages(), fitted.pdf().renderer(), method, model, fitted.dropped(),
                fallbackReason);
    }
}
