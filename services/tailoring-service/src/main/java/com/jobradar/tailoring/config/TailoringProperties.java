package com.jobradar.tailoring.config;

import com.jobradar.tailoring.application.TailoringSettings;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobradar.tailoring.*}.
 *
 * @param auto               which scored matches are tailored without the user asking
 * @param llm                the bullet-selection call
 * @param typstPath          Typst binary name (looked up on the PATH) or path; PDFBox renders when absent
 * @param typstTimeout       longest one Typst compile may take
 * @param onDemandTimeout    how long {@code POST /cv-versions} waits before answering 202 with a PENDING version
 * @param pendingStaleAfter  a PENDING version older than this belongs to a crashed run
 * @param atsCacheTtl        how long base CV scores are served from {@code ats_report}
 * @param idempotencyWindow  how long an {@code Idempotency-Key} replays its first answer
 * @param maxMissingKeywords how many missing keywords a version and a report keep
 * @param storage            where PDFs go
 * @param clients            downstream services
 */
@ConfigurationProperties("jobradar.tailoring")
public record TailoringProperties(
        @DefaultValue Auto auto,
        @DefaultValue Llm llm,
        @DefaultValue("typst") String typstPath,
        @DefaultValue("30s") Duration typstTimeout,
        @DefaultValue("55s") Duration onDemandTimeout,
        @DefaultValue("10m") Duration pendingStaleAfter,
        @DefaultValue("6h") Duration atsCacheTtl,
        @DefaultValue("24h") Duration idempotencyWindow,
        @DefaultValue("15") int maxMissingKeywords,
        @DefaultValue Storage storage,
        @DefaultValue Clients clients) {

    public TailoringSettings settings() {
        return new TailoringSettings(onDemandTimeout, pendingStaleAfter, atsCacheTtl, idempotencyWindow,
                maxMissingKeywords);
    }

    /** @param minWarmFit a WARM match needs at least this fit (0 to 100); every eligible HOT match qualifies */
    public record Auto(@DefaultValue("60") double minWarmFit) {}

    /**
     * @param profile         llm-gateway profile; "smart" because choosing a CV's content is worth it
     * @param maxTokens       reply budget; the answer is a list of short references
     * @param maxPostingChars the posting description is cut here in the prompt
     */
    public record Llm(@DefaultValue("smart") String profile, @DefaultValue("600") int maxTokens,
            @DefaultValue("6000") int maxPostingChars) {}

    /**
     * S3 (MinIO locally) when {@code bucket} is set, the local directory otherwise.
     *
     * @param endpoint  for MinIO or another S3-compatible store; empty for AWS itself
     * @param pathStyle MinIO needs path-style URLs ({@code endpoint/bucket/key})
     * @param accessKey from the environment; empty uses the SDK's default credential chain
     * @param secretKey from the environment, never committed
     */
    public record Storage(String bucket, String endpoint, @DefaultValue("us-east-1") String region,
            @DefaultValue("true") boolean pathStyle, String accessKey, String secretKey,
            @DefaultValue("./data/cv") String localDir) {

        public boolean s3() {
            return bucket != null && !bucket.isBlank();
        }

        public boolean staticCredentials() {
            return accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank();
        }
    }

    /** Timeouts follow docs/v2/06-api-contracts.md: connect 1 s, read 5 s, LLM calls 60 s. */
    public record Clients(
            @DefaultValue("http://localhost:8082") URI profileService,
            @DefaultValue("http://localhost:8083") URI ingestionService,
            @DefaultValue("http://localhost:8088") URI llmGateway,
            @DefaultValue("1s") Duration connectTimeout,
            @DefaultValue("5s") Duration readTimeout,
            @DefaultValue("60s") Duration llmReadTimeout) {}
}
