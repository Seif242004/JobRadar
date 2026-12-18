package com.jobradar.matching.config;

import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.FitMapping;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobradar.matching.*}.
 *
 * @param fit                how similarity becomes a fit, and which postings are worth an LLM call
 * @param weights            blend weights of the embedding, ranker and LLM signals
 * @param rerank             the LLM call
 * @param sourcePriors       ranker feature: prior quality of each source, in [0, 1]
 * @param defaultSourcePrior prior for a source not listed
 * @param clients            downstream services
 */
@ConfigurationProperties("jobradar.matching")
public record MatchingProperties(
        @DefaultValue Fit fit,
        @DefaultValue Weights weights,
        @DefaultValue Rerank rerank,
        Map<String, Double> sourcePriors,
        @DefaultValue("0.5") double defaultSourcePrior,
        @DefaultValue Clients clients) {

    public MatchingProperties {
        sourcePriors = sourcePriors == null ? Map.of() : Map.copyOf(sourcePriors);
    }

    public double sourcePrior(String source) {
        return source == null ? defaultSourcePrior : sourcePriors.getOrDefault(source, defaultSourcePrior);
    }

    /**
     * @param similarityFloor   mean cosine similarity mapped to fit 0
     * @param similarityCeiling mean cosine similarity mapped to fit 100
     * @param topBullets        how many of the user's closest bullets are averaged
     * @param rerankMinFit      only postings with at least this embedding fit are sent to the LLM, which
     *                          keeps the LLM to the top few postings a day
     */
    public record Fit(
            @DefaultValue("0.30") double similarityFloor,
            @DefaultValue("0.70") double similarityCeiling,
            @DefaultValue("5") int topBullets,
            @DefaultValue("55") double rerankMinFit) {

        public FitMapping mapping() {
            return new FitMapping(similarityFloor, similarityCeiling);
        }
    }

    /** Relative weights; renormalised over the signals present for each match. */
    public record Weights(
            @DefaultValue("0.4") double embedding,
            @DefaultValue("0.2") double ranker,
            @DefaultValue("0.4") double llm) {

        public BlendWeights blendWeights() {
            return new BlendWeights(embedding, ranker, llm);
        }
    }

    /**
     * @param profile   llm-gateway profile (fast, smart, cheap, local or provider/model)
     * @param maxTokens reply budget; the verdict is a short JSON object
     * @param perMinute most reranks started per minute, to stay inside a free provider's rate limit;
     *                  matches over it keep the other signals and get their verdict on a later rescore
     */
    public record Rerank(@DefaultValue("fast") String profile, @DefaultValue("200") int maxTokens,
            @DefaultValue("15") int perMinute) {}

    /**
     * Timeouts follow docs/v2/06-api-contracts.md: connect 1 s, read 5 s, LLM calls 60 s.
     */
    public record Clients(
            @DefaultValue("http://localhost:8082") URI profileService,
            @DefaultValue("http://localhost:8083") URI ingestionService,
            @DefaultValue("http://localhost:8088") URI llmGateway,
            @DefaultValue("http://localhost:8090") URI rankerService,
            @DefaultValue("1s") Duration connectTimeout,
            @DefaultValue("5s") Duration readTimeout,
            @DefaultValue("60s") Duration llmReadTimeout) {}
}
