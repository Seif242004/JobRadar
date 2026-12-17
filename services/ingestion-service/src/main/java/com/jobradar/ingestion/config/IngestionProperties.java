package com.jobradar.ingestion.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobradar.ingestion.*}. Secrets (Gmail OAuth client and refresh token, Himalayas key) come
 * from environment variables with no default; everything here is safe to commit.
 *
 * @param seedSources upsert {@link #sources()} into the {@code source} table at startup
 * @param sources     the configured sources; each environment switches them on and off with {@code enabled}
 */
@ConfigurationProperties("jobradar.ingestion")
public record IngestionProperties(
        @DefaultValue Scheduling scheduling,
        @DefaultValue Http http,
        @DefaultValue Rules rules,
        @DefaultValue Trust trust,
        @DefaultValue Gmail gmail,
        @DefaultValue Himalayas himalayas,
        @DefaultValue JSearch jsearch,
        @DefaultValue("true") boolean seedSources,
        List<Source> sources) {

    public IngestionProperties {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    /**
     * @param enabled    runs the dispatcher; off in tests and on a laptop unless asked for
     * @param jitter     largest extra wait as a share of an interval schedule, so sources do not start together
     * @param earlyStart how much earlier than its schedule a source may start. The one-process deploy runs
     *                   the dispatcher only during a short pass every 2 hours, so a PT2H source last run
     *                   1 h 58 min ago must count as due or it would wait for the pass after
     */
    public record Scheduling(@DefaultValue("false") boolean enabled, @DefaultValue("0.1") double jitter,
            @DefaultValue("PT0S") java.time.Duration earlyStart) {}

    /**
     * @param manualRatePerMinute request budget per host for pages users paste
     * @param robotsTtl           how long a host's robots.txt is trusted before it is fetched again
     */
    public record Http(
            @DefaultValue("5s") Duration connectTimeout,
            @DefaultValue("20s") Duration readTimeout,
            @DefaultValue("20") int manualRatePerMinute,
            @DefaultValue("12h") Duration robotsTtl) {}

    public record Rules(
            @DefaultValue("14d") Duration dedupeWindow,
            @DefaultValue("2") int closeAfterMissedRuns,
            @DefaultValue("20000") int maxDescriptionChars,
            @DefaultValue("30m") Duration leaseDuration,
            @DefaultValue("30d") Duration staleAfter) {}

    /**
     * @param weights score deducted per flag, by flag name (for example {@code PAY_TO_APPLY: 0.6});
     *                flags not listed keep their default weight
     */
    public record Trust(
            Map<String, Double> weights,
            @DefaultValue("0.4") double lowTrustBelow,
            @DefaultValue("150") int minDescriptionChars,
            @DefaultValue("3000") double unrealisticMonthlyUsd) {

        public Trust {
            weights = weights == null ? Map.of() : Map.copyOf(weights);
        }
    }

    public record Gmail(
            String clientId,
            String clientSecret,
            String refreshToken,
            @DefaultValue("JobRadar") String label,
            @DefaultValue("7") int lookbackDays,
            @DefaultValue("300") int maxMessagesPerRun,
            @DefaultValue("https://oauth2.googleapis.com/token") String tokenUrl,
            @DefaultValue("https://gmail.googleapis.com/gmail/v1") String apiUrl) {

        @Override
        public String toString() {
            return "Gmail[label=" + label + "]"; // never print the secret or the token
        }
    }

    public record Himalayas(String apiKey) {

        @Override
        public String toString() {
            return "Himalayas[apiKey=" + (apiKey == null || apiKey.isBlank() ? "unset" : "set") + "]";
        }
    }

    /**
     * One source to seed.
     *
     * @param key                {@code <type>:<name>}, for example {@code greenhouse:gitlab}
     * @param schedule           ISO-8601 interval ({@code PT1H}) or Spring cron
     * @param rateLimitPerMinute requests per minute to the source's host
     * @param config             connector settings ({@code boardToken}, {@code companyName}, {@code locations}...)
     */
    /** JSearch (Google for Jobs) on RapidAPI; an empty key skips the jsearch sources. */
    public record JSearch(String apiKey, @DefaultValue("https://jsearch.p.rapidapi.com") String baseUrl) {

        @Override
        public String toString() {
            return "JSearch[apiKey=" + (apiKey == null || apiKey.isBlank() ? "unset" : "set") + ", baseUrl=" + baseUrl + "]";
        }
    }

    public record Source(
            String key,
            String type,
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT1H") String schedule,
            @DefaultValue("30") int rateLimitPerMinute,
            Map<String, Object> config) {

        public Source {
            config = config == null ? Map.of() : Map.copyOf(config);
        }
    }
}
