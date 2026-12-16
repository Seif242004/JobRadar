package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceBlockedException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PublicBoardConnectorTests {

    private static final String LISTING = "https://wuzzuf.net/a/IT-Software-Development-Jobs-in-Egypt";
    private static final String JAVA_JOB = "https://wuzzuf.net/jobs/p/AbC123xyz-Senior-Java-Developer-Acme-Cairo-Egypt";

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .on("https://wuzzuf.net/robots.txt", FetchResponse.ok("User-agent: *\nAllow: /\nDisallow: /*?q=\n"));
    private final Clock clock = Clock.systemUTC();
    private final RobotsCache robots = new RobotsCache(http, Fixtures.noWaitLimiter(), clock, Duration.ofHours(1), 60);
    private final PublicBoardConnector connector =
            new PublicBoardConnector("wuzzuf", http, Fixtures.noWaitLimiter(), robots, clock);

    private static SourceDefinition source(Map<String, Object> extra) {
        Map<String, Object> config = new HashMap<>(Map.of(
                "listingUrls", LISTING,
                "jobUrlPattern", "^https://wuzzuf\\.net/jobs/p/[A-Za-z0-9]+-",
                "idPattern", "/jobs/p/([A-Za-z0-9]+)-",
                "keywords", "developer, engineer"));
        config.putAll(extra);
        return Sources.of("wuzzuf:test", "wuzzuf", config);
    }

    @Test
    void readsJobPagesLinkedFromAListingKeepingOnlyMatchingKeywords() {
        http.fixture(LISTING, "wuzzuf/listing.html").fixture(JAVA_JOB, "wuzzuf/job.html");

        List<RawPosting> postings = connector.fetch(source(Map.of()));

        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.source()).isEqualTo("wuzzuf");
            assertThat(p.externalId()).isEqualTo("AbC123xyz");
            assertThat(p.title()).isEqualTo("Senior Java Developer");
            assertThat(p.companyName()).isEqualTo("Acme");
            assertThat(p.location()).isEqualTo("Cairo, Egypt");
            assertThat(p.description()).contains("Spring Boot microservices");
            assertThat(p.channelHint()).isEqualTo(ApplyChannel.WEB);
            assertThat(p.applyUrl()).isEqualTo(JAVA_JOB);
            assertThat(p.postedAt()).isEqualTo(Instant.parse("2026-12-14T08:00:00Z"));
        });
        // The accountant job was filtered out by keyword before any request was made for it.
        assertThat(http.requested).doesNotContain("https://wuzzuf.net/jobs/p/Zz9yY8-Accountant-Acme-Giza-Egypt?o=2");
    }

    @Test
    void aJobPageReadInTheLastDayIsNotDownloadedAgain() {
        http.fixture(LISTING, "wuzzuf/listing.html").fixture(JAVA_JOB, "wuzzuf/job.html");

        connector.fetch(source(Map.of()));
        connector.fetch(source(Map.of()));

        assertThat(http.requested.stream().filter(JAVA_JOB::equals)).hasSize(1);
    }

    @Test
    void sitemapJobsComeNewestFirstAndRespectTheCap() {
        String sitemap = "https://wuzzuf.net/sitemap-job-1.xml";
        http.fixture(sitemap, "wuzzuf/sitemap.xml")
                .fixture("https://wuzzuf.net/jobs/p/New222-Data-Engineer-Beta-Cairo-Egypt", "wuzzuf/job.html");

        List<RawPosting> postings = connector.fetch(source(Map.of("listingUrls", "", "sitemapUrl", sitemap,
                "keywords", "", "maxJobsPerRun", 1)));

        assertThat(postings).singleElement().extracting(RawPosting::externalId).isEqualTo("New222");
    }

    @Test
    void robotsTxtDisallowedPagesAreNeverRequested() {
        http.on("https://wuzzuf.net/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /jobs/\n"))
                .fixture(LISTING, "wuzzuf/listing.html");

        assertThat(connector.fetch(source(Map.of()))).isEmpty();
        assertThat(http.requested).doesNotContain(JAVA_JOB);
    }

    @Test
    void aHumanCheckPausesTheSourceInsteadOfWorkingAroundIt() {
        http.fixture(LISTING, "wuzzuf/challenge.html");

        assertThatThrownBy(() -> connector.fetch(source(Map.of())))
                .isInstanceOf(SourceBlockedException.class)
                .satisfies(e -> assertThat(((SourceRateLimitedException) e).retryAfter()).isEqualTo(Duration.ofHours(12)));
    }

    @Test
    void forbiddenAndRateLimitedAnswersPauseTheSource() {
        http.on(LISTING, FetchResponse.status(403));
        assertThatThrownBy(() -> connector.fetch(source(Map.of()))).isInstanceOf(SourceBlockedException.class);

        http.on(LISTING, new FetchResponse(429, "", Duration.ofMinutes(30)));
        assertThatThrownBy(() -> connector.fetch(source(Map.of())))
                .isInstanceOf(SourceRateLimitedException.class)
                .satisfies(e -> assertThat(((SourceRateLimitedException) e).retryAfter()).isEqualTo(Duration.ofMinutes(30)));
    }

    @Test
    void aJobPageWithJobDataIsNotMistakenForAChallenge() {
        assertThat(PublicBoardConnector.looksLikeAChallenge(Fixtures.read("wuzzuf/job.html"))).isFalse();
        assertThat(PublicBoardConnector.looksLikeAChallenge(Fixtures.read("wuzzuf/challenge.html"))).isTrue();
    }
}
