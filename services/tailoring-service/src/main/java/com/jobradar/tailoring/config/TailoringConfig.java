package com.jobradar.tailoring.config;

import com.jobradar.tailoring.application.AtsService;
import com.jobradar.tailoring.application.AutoTailoring;
import com.jobradar.tailoring.application.ColdEmailWriter;
import com.jobradar.tailoring.application.CvPlanner;
import com.jobradar.tailoring.application.CvVersionQueries;
import com.jobradar.tailoring.application.LineRewriter;
import com.jobradar.tailoring.application.LlmBulletSelector;
import com.jobradar.tailoring.application.OnDemandTailoring;
import com.jobradar.tailoring.application.PageFitter;
import com.jobradar.tailoring.application.TailoringPipeline;
import com.jobradar.tailoring.application.TailoringRunner;
import com.jobradar.tailoring.application.TailoringSettings;
import com.jobradar.tailoring.application.UserErasure;
import com.jobradar.tailoring.application.port.AtsReportStore;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.PdfTextReader;
import com.jobradar.tailoring.application.port.PostingCatalog;
import com.jobradar.tailoring.application.port.ProfileDirectory;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import com.jobradar.tailoring.domain.TailorPolicy;
import com.jobradar.tailoring.domain.ats.AtsScorer;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.selection.BulletBalancer;
import com.jobradar.tailoring.domain.selection.CvShape;
import com.jobradar.tailoring.domain.selection.DeterministicSelector;
import com.jobradar.tailoring.domain.selection.SelectionLimits;
import com.jobradar.tailoring.domain.selection.SelectionValidator;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the domain rules and use cases, which are plain classes without Spring annotations so they
 * can be unit-tested with {@code new}. All business time comes from the clock bean so tests can pin it.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TailoringProperties.class)
public class TailoringConfig {

    static final String SKILLS = "/skills/skills.txt";

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    TailoringSettings tailoringSettings(TailoringProperties properties) {
        return properties.settings();
    }

    // ---------------- domain rules ----------------

    @Bean
    SkillDictionary skillDictionary() {
        try (InputStream in = TailoringConfig.class.getResourceAsStream(SKILLS)) {
            if (in == null) {
                throw new IllegalStateException(SKILLS + " is missing from the classpath");
            }
            return SkillDictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Bean
    AtsScorer atsScorer(SkillDictionary skills) {
        return new AtsScorer(skills);
    }

    @Bean
    TailorPolicy tailorPolicy(TailoringProperties properties) {
        return new TailorPolicy(properties.auto().minWarmFit());
    }

    @Bean
    SelectionValidator selectionValidator() {
        return new SelectionValidator(SelectionLimits.defaults());
    }

    @Bean
    BulletBalancer bulletBalancer() {
        return new BulletBalancer(CvShape.defaults());
    }

    @Bean
    DeterministicSelector deterministicSelector(SkillDictionary skills, BulletBalancer balancer) {
        return new DeterministicSelector(skills, balancer);
    }

    // ---------------- use cases ----------------

    @Bean
    AtsService atsService(ProfileDirectory profiles, PostingCatalog postings, AtsReportStore reports, AtsScorer scorer,
            TailoringSettings settings, Clock clock) {
        return new AtsService(profiles, postings, reports, scorer, settings, clock);
    }

    @Bean
    LlmBulletSelector llmBulletSelector(ChatGateway chat, SelectionValidator validator, JsonMapper json,
            TailoringProperties properties) {
        return new LlmBulletSelector(chat, validator, json, properties.llm().maxTokens(),
                properties.llm().maxPostingChars());
    }

    @Bean
    CvPlanner cvPlanner(ChatGateway chat, SkillDictionary skills, JsonMapper json, TailoringProperties properties) {
        // The plan answers with every skill and bullet reference and a summary: more than a bullet pick.
        return new CvPlanner(chat, skills, json, Math.max(1_200, properties.llm().maxTokens()),
                properties.llm().maxPostingChars());
    }

    @Bean
    ColdEmailWriter coldEmailWriter(ChatGateway chat, SkillDictionary skills, JsonMapper json,
            TailoringProperties properties) {
        return new ColdEmailWriter(chat, skills, json, Math.max(600, properties.llm().maxTokens()),
                properties.llm().maxPostingChars());
    }

    @Bean
    LineRewriter lineRewriter(ChatGateway chat, SkillDictionary skills, JsonMapper json) {
        return new LineRewriter(chat, skills, json, 400);
    }

    @Bean
    PageFitter pageFitter(PdfRenderer renderer) {
        return new PageFitter(renderer);
    }

    @Bean
    TailoringPipeline tailoringPipeline(AtsScorer scorer, AtsService ats, LlmBulletSelector llm,
            DeterministicSelector fallback, BulletBalancer balancer, PageFitter fitter, PdfTextReader pdfText,
            CvStorage storage, TailoringSettings settings, Clock clock) {
        return new TailoringPipeline(scorer, ats, llm, fallback, balancer, fitter, pdfText, storage, settings, clock);
    }

    @Bean
    TailoringRunner tailoringRunner(TailoringPipeline pipeline, CvVersionStore versions,
            ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
        return new TailoringRunner(pipeline, versions, events, tx, clock);
    }

    @Bean
    AutoTailoring autoTailoring(TailorPolicy policy, CvVersionStore versions, ProfileDirectory profiles,
            PostingCatalog postings, TailoringRunner runner, TransactionTemplate tx, TailoringSettings settings,
            Clock clock) {
        return new AutoTailoring(policy, versions, profiles, postings, runner, tx, settings, clock);
    }

    @Bean
    OnDemandTailoring onDemandTailoring(ProfileDirectory profiles, PostingCatalog postings, CvVersionStore versions,
            TailorRequestStore requests, TailoringRunner runner,
            @Qualifier("applicationTaskExecutor") Executor executor, TransactionTemplate tx, TailoringSettings settings,
            Clock clock) {
        // Boot's task executor (virtual threads, drained on shutdown): a run that outlives its request
        // keeps going there.
        return new OnDemandTailoring(profiles, postings, versions, requests, runner, executor, tx, settings, clock);
    }

    @Bean
    CvVersionQueries cvVersionQueries(CvVersionStore versions, CvStorage storage) {
        return new CvVersionQueries(versions, storage);
    }

    @Bean
    UserErasure userErasure(CvVersionStore versions, AtsReportStore reports, TailorRequestStore requests,
            CvStorage storage, TransactionTemplate tx) {
        return new UserErasure(versions, reports, requests, storage, tx);
    }
}
