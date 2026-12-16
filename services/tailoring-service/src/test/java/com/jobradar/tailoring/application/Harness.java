package com.jobradar.tailoring.application;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.TailorPolicy;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.selection.BulletBalancer;
import com.jobradar.tailoring.domain.selection.CvShape;
import com.jobradar.tailoring.domain.selection.DeterministicSelector;
import com.jobradar.tailoring.domain.selection.SelectionLimits;
import com.jobradar.tailoring.domain.selection.SelectionValidator;
import com.jobradar.tailoring.infra.pdf.PdfBoxRenderer;
import com.jobradar.tailoring.infra.pdf.PdfBoxTextReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The application layer wired as in production, with the real domain, the real PDFBox renderer and
 * in-memory adapters in place of HTTP, JDBC and S3.
 */
final class Harness {

    static final SkillDictionary SKILLS = Fixtures.skills();

    final Map<UUID, Profile> profiles = new HashMap<>();
    final Map<UUID, Posting> postings = new HashMap<>();
    final Fakes.Versions versions = new Fakes.Versions();
    final Fakes.Reports reports = new Fakes.Reports();
    final Fakes.Requests requests = new Fakes.Requests();
    final Fakes.Storage storage = new Fakes.Storage();
    final Fakes.ScriptedChat chat = new Fakes.ScriptedChat();
    final List<Object> events = new ArrayList<>();
    final TransactionTemplate tx = Fakes.noTransactions();
    final TailoringSettings settings = TailoringSettings.defaults();
    final AtsScorer scorer = new AtsScorer(SKILLS);
    final AtsService ats;
    final TailoringPipeline pipeline;
    final TailoringRunner runner;

    Harness() {
        this(new PdfBoxRenderer());
    }

    Harness(PdfRenderer renderer) {
        profiles.put(Fixtures.USER, Fixtures.profile());
        postings.put(Fixtures.POSTING, Fixtures.posting());
        ats = new AtsService(id -> Optional.ofNullable(profiles.get(id)), id -> Optional.ofNullable(postings.get(id)),
                reports, scorer, settings, Fixtures.CLOCK);
        BulletBalancer balancer = new BulletBalancer(CvShape.defaults());
        pipeline = new TailoringPipeline(scorer, ats,
                new LlmBulletSelector(chat, new SelectionValidator(SelectionLimits.defaults()),
                        JsonMapper.builder().build(), 600, 6000),
                new DeterministicSelector(SKILLS, balancer), balancer, new PageFitter(renderer),
                new PdfBoxTextReader(), storage, settings, Fixtures.CLOCK);
        runner = new TailoringRunner(pipeline, versions, events::add, tx, Fixtures.CLOCK);
    }

    AutoTailoring autoTailoring(int minWarmFit) {
        return new AutoTailoring(new TailorPolicy(minWarmFit), versions,
                id -> Optional.ofNullable(profiles.get(id)), id -> Optional.ofNullable(postings.get(id)), runner, tx,
                settings, Fixtures.CLOCK);
    }
}
