package com.jobradar.ingestion.config;

import com.jobradar.ingestion.application.IngestionRules;
import com.jobradar.ingestion.application.SeedSources;
import com.jobradar.ingestion.application.SourceSeeder;
import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.DeduplicationPolicy;
import com.jobradar.ingestion.domain.PostingPreparer;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.TrustFlag;
import com.jobradar.ingestion.domain.TrustScorer;
import com.jobradar.ingestion.domain.TrustWeights;
import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The pipeline's pure parts, built from {@link IngestionProperties}. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IngestionProperties.class)
class IngestionConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    IngestionRules ingestionRules(IngestionProperties properties) {
        IngestionProperties.Rules rules = properties.rules();
        return new IngestionRules(rules.dedupeWindow(), rules.closeAfterMissedRuns(), rules.maxDescriptionChars(),
                rules.leaseDuration(), rules.staleAfter());
    }

    @Bean
    TrustScorer trustScorer(IngestionProperties properties) {
        IngestionProperties.Trust trust = properties.trust();
        Map<TrustFlag, Double> weights = new EnumMap<>(TrustFlag.class);
        trust.weights().forEach((flag, weight) -> {
            try {
                weights.put(TrustFlag.valueOf(flag.strip().toUpperCase(java.util.Locale.ROOT).replace('-', '_')), weight);
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("jobradar.ingestion.trust.weights names an unknown flag: " + flag, e);
            }
        });
        return new TrustScorer(new TrustWeights(weights, trust.lowTrustBelow(), trust.minDescriptionChars(),
                trust.unrealisticMonthlyUsd()));
    }

    @Bean
    PostingPreparer postingPreparer(TrustScorer trustScorer, IngestionRules rules) {
        return new PostingPreparer(trustScorer, rules.maxDescriptionChars());
    }

    @Bean
    DeduplicationPolicy deduplicationPolicy(IngestionRules rules) {
        return new DeduplicationPolicy(rules.dedupeWindow());
    }

    /** Runs execute on virtual threads: a run mostly waits on HTTP and on its rate-limit slots. */
    @Bean(destroyMethod = "close")
    ExecutorService sourceRunExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("source-run-", 0).factory());
    }

    @Bean
    SeedSources seedSources(IngestionProperties properties) {
        return new SeedSources(properties.sources().stream()
                .map(s -> new SourceDefinition(s.key(), s.type(), new SourceConfig(s.config()), s.enabled(), s.schedule(),
                        s.rateLimitPerMinute(), null, null))
                .toList());
    }

    @Bean
    @ConditionalOnProperty(name = "jobradar.ingestion.seed-sources", havingValue = "true", matchIfMissing = true)
    SourceSeeder sourceSeeder(SeedSources seed, SourceStore sources) {
        return new SourceSeeder(seed, sources);
    }
}
