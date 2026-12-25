package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The fixture is part of the live answer of 2026-12-25 (see fixtures/README.md). */
class AmazonJobsConnectorTests {

    private static final String ROBOTS = "https://www.amazon.jobs/robots.txt";
    private static final SourceDefinition EGYPT = Sources.of("amazon:egypt", "amazon",
            Map.of("country", "EGY", "keywords", "software, engineer"));

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .on(ROBOTS, FetchResponse.ok("User-agent: *\nDisallow: /internal\nDisallow: /en/internal\n"))
            .fixture(AmazonJobsConnector.searchUrl("EGY").toString(), "amazon/search-egypt.json");
    private final AmazonJobsConnector connector = new AmazonJobsConnector(Fixtures.jsonFetch(http),
            new RobotsCache(http, Fixtures.noWaitLimiter(), Clock.systemUTC(), Duration.ofHours(1), 0));

    @Test
    void keepsTheTechRolesAndLeavesOutTemplates() {
        List<RawPosting> postings = connector.fetch(EGYPT);

        assertThat(postings).extracting(RawPosting::title).containsExactly(
                "2027 Software Dev Engineer Intern - Cairo, Egypt",
                "Automation Engineer, Reliability Maintenance Engineering");
        RawPosting intern = postings.getFirst();
        assertThat(intern.externalId()).isEqualTo("10631742");
        assertThat(intern.companyName()).isEqualTo("Amazon");
        assertThat(intern.location()).isEqualTo("Cairo, Egypt");
        assertThat(intern.channelHint()).isEqualTo(ApplyChannel.WEB);
        assertThat(intern.applyUrl()).isEqualTo(
                "https://www.amazon.jobs/en/jobs/10631742/2027-software-dev-engineer-intern-cairo-egypt");
        assertThat(intern.postedAt()).isEqualTo(Instant.parse("2026-12-17T00:00:00Z"));
        assertThat(intern.description()).contains("Basic qualifications:").doesNotContain("<br/>");
    }

    @Test
    void readsADatePaddedWithASpace() {
        assertThat(connector.fetch(Sources.of("amazon:egypt", "amazon", Map.of("keywords", "legal"))))
                .singleElement()
                .satisfies(p -> assertThat(p.postedAt()).isEqualTo(Instant.parse("2026-11-04T00:00:00Z")));
    }

    @Test
    void asksNothingMoreWhenRobotsTxtDisallowsTheSearch() {
        http.on(ROBOTS, FetchResponse.ok("User-agent: *\nDisallow: /en/search.json\n"));

        assertThatThrownBy(() -> connector.fetch(EGYPT)).isInstanceOf(SourceFetchException.class);
        assertThat(http.requested).containsExactly(ROBOTS);
    }
}
