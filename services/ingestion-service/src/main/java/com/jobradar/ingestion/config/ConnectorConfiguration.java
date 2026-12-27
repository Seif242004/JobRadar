package com.jobradar.ingestion.config;

import com.jobradar.ingestion.infra.gmail.GmailAlertConnector;
import com.jobradar.ingestion.infra.gmail.GmailSettings;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.JdkHttpFetcher;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.infra.source.AmazonJobsConnector;
import com.jobradar.ingestion.infra.source.ArbeitnowConnector;
import com.jobradar.ingestion.infra.source.AshbyConnector;
import com.jobradar.ingestion.infra.source.BreezyConnector;
import com.jobradar.ingestion.infra.source.PersonioConnector;
import com.jobradar.ingestion.infra.source.RecruiteeConnector;
import com.jobradar.ingestion.infra.source.SmartRecruitersConnector;
import com.jobradar.ingestion.infra.source.AtsJobSource;
import com.jobradar.ingestion.infra.source.GreenhouseConnector;
import com.jobradar.ingestion.infra.source.HimalayasConnector;
import com.jobradar.ingestion.infra.source.JobicyConnector;
import com.jobradar.ingestion.infra.source.JSearchConnector;
import com.jobradar.ingestion.infra.source.LeverConnector;
import com.jobradar.ingestion.infra.source.MCloudConnector;
import com.jobradar.ingestion.infra.source.OracleRecruitingConnector;
import com.jobradar.ingestion.infra.source.PublicBoardConnector;
import com.jobradar.ingestion.infra.source.RemoteOkConnector;
import com.jobradar.ingestion.infra.source.RemotiveConnector;
import com.jobradar.ingestion.infra.source.WorkableBoardConnector;
import com.jobradar.ingestion.infra.source.WorkableSearchConnector;
import com.jobradar.ingestion.infra.web.HttpApplyLinkProbe;
import com.jobradar.ingestion.infra.web.UrlGuard;
import com.jobradar.ingestion.infra.web.UrlPostingReader;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Network access: one rate limiter and robots cache for the process, and every connector. */
@Configuration(proxyBeanMethods = false)
class ConnectorConfiguration {

    @Bean
    @ConditionalOnMissingBean
    HostRateLimiter hostRateLimiter(Clock clock) {
        return HostRateLimiter.realTime(clock);
    }

    /** For the documented JSON APIs; follows redirects. */
    @Bean
    @Qualifier("apiHttp")
    @ConditionalOnMissingBean(name = "apiHttpFetcher")
    HttpFetcher apiHttpFetcher(IngestionProperties properties) {
        return new JdkHttpFetcher(properties.http().connectTimeout(), properties.http().readTimeout(), true);
    }

    /** For pages users paste; every redirect is vetted by {@link UrlPostingReader} instead. */
    @Bean
    @Qualifier("pageHttp")
    @ConditionalOnMissingBean(name = "pageHttpFetcher")
    HttpFetcher pageHttpFetcher(IngestionProperties properties) {
        return new JdkHttpFetcher(properties.http().connectTimeout(), properties.http().readTimeout(), false);
    }

    @Bean
    JsonFetch jsonFetch(@Qualifier("apiHttp") HttpFetcher http, HostRateLimiter limiter, JsonMapper json) {
        return new JsonFetch(http, limiter, json);
    }

    @Bean
    RobotsCache robotsCache(@Qualifier("apiHttp") HttpFetcher http, HostRateLimiter limiter, Clock clock,
            IngestionProperties properties) {
        return new RobotsCache(http, limiter, clock, properties.http().robotsTtl(), properties.http().manualRatePerMinute());
    }

    @Bean
    GreenhouseConnector greenhouseConnector(JsonFetch json) {
        return new GreenhouseConnector(json);
    }

    @Bean
    LeverConnector leverConnector(JsonFetch json) {
        return new LeverConnector(json);
    }

    @Bean
    AshbyConnector ashbyConnector(JsonFetch json) {
        return new AshbyConnector(json);
    }

    @Bean
    SmartRecruitersConnector smartRecruitersConnector(JsonFetch json) {
        return new SmartRecruitersConnector(json);
    }

    @Bean
    RecruiteeConnector recruiteeConnector(JsonFetch json) {
        return new RecruiteeConnector(json);
    }

    @Bean
    BreezyConnector breezyConnector(JsonFetch json) {
        return new BreezyConnector(json);
    }

    @Bean
    PersonioConnector personioConnector(JsonFetch json) {
        return new PersonioConnector(json);
    }

    @Bean
    WorkableBoardConnector workableBoardConnector(JsonFetch json, Clock clock) {
        return new WorkableBoardConnector(json, clock);
    }

    @Bean
    WorkableSearchConnector workableSearchConnector(JsonFetch json) {
        return new WorkableSearchConnector(json);
    }

    @Bean
    RemotiveConnector remotiveConnector(JsonFetch json) {
        return new RemotiveConnector(json);
    }

    @Bean
    ArbeitnowConnector arbeitnowConnector(JsonFetch json) {
        return new ArbeitnowConnector(json);
    }

    /** Jobicy's remote jobs; their terms allow a new pass at most once an hour. */
    @Bean
    JobicyConnector jobicyConnector(JsonFetch json) {
        return new JobicyConnector(json);
    }

    /** Remote OK's remote jobs; their terms ask for a followed link back and the name as source. */
    @Bean
    RemoteOkConnector remoteOkConnector(JsonFetch json) {
        return new RemoteOkConnector(json);
    }

    @Bean
    HimalayasConnector himalayasConnector(JsonFetch json, IngestionProperties properties) {
        return new HimalayasConnector(json, properties.himalayas().apiKey());
    }

    /** Amazon's careers site, while its robots.txt allows it. */
    @Bean
    AmazonJobsConnector amazonJobsConnector(JsonFetch json, RobotsCache robots) {
        return new AmazonJobsConnector(json, robots);
    }

    @Bean
    JSearchConnector jSearchConnector(JsonFetch json, IngestionProperties properties) {
        return new JSearchConnector(json, properties.jsearch().apiKey(), properties.jsearch().baseUrl());
    }

    /** Wuzzuf's public listing and job pages, within its robots.txt. */
    @Bean
    PublicBoardConnector wuzzufConnector(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock) {
        return new PublicBoardConnector("wuzzuf", http, limiter, robots, clock);
    }

    /** Bayt's public listing and job pages, within its robots.txt. */
    @Bean
    PublicBoardConnector baytConnector(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock) {
        return new PublicBoardConnector("bayt", http, limiter, robots, clock);
    }

    /** Employers' career sites on SAP SuccessFactors (VOIS, Capgemini), within each site's robots.txt. */
    @Bean
    PublicBoardConnector successFactorsConnector(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock) {
        return new PublicBoardConnector("successfactors", http, limiter, robots, clock);
    }

    /** Employers' career sites on Avature (Siemens), within each site's robots.txt. */
    @Bean
    PublicBoardConnector avatureConnector(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock) {
        return new PublicBoardConnector("avature", http, limiter, robots, clock);
    }

    /** Employers' own career sites on any other system (Workday, Phenom, Radancy, ...), within each robots.txt. */
    @Bean
    PublicBoardConnector careersConnector(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock) {
        return new PublicBoardConnector("careers", http, limiter, robots, clock);
    }

    /** Employers' career sites on Oracle Recruiting, within each site's robots.txt. */
    @Bean
    OracleRecruitingConnector oracleRecruitingConnector(JsonFetch json, RobotsCache robots) {
        return new OracleRecruitingConnector(json, robots);
    }

    /** Employers' career sites on M-Cloud (DXC), within its robots.txt. */
    @Bean
    MCloudConnector mCloudConnector(JsonFetch json, RobotsCache robots) {
        return new MCloudConnector(json, robots);
    }

    @Bean
    GmailAlertConnector gmailAlertConnector(IngestionProperties properties, JsonMapper json) {
        IngestionProperties.Gmail gmail = properties.gmail();
        return GmailAlertConnector.overHttp(new GmailSettings(gmail.clientId(), gmail.clientSecret(), gmail.refreshToken(),
                gmail.label(), gmail.lookbackDays(), gmail.maxMessagesPerRun(), gmail.tokenUrl(), gmail.apiUrl()), json);
    }

    /** Looks at apply pages for the apply-link check, under the same rules as a pasted link. */
    @Bean
    HttpApplyLinkProbe applyLinkProbe(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, Clock clock, IngestionProperties properties) {
        return new HttpApplyLinkProbe(http, limiter, robots, UrlGuard.PUBLIC_ONLY, clock,
                properties.linkCheck().perMinute());
    }

    @Bean
    UrlPostingReader urlPostingReader(@Qualifier("pageHttp") HttpFetcher http, HostRateLimiter limiter,
            RobotsCache robots, List<AtsJobSource> ats, IngestionProperties properties) {
        return new UrlPostingReader(http, limiter, robots, ats, properties.http().manualRatePerMinute(),
                UrlGuard.PUBLIC_ONLY);
    }
}
