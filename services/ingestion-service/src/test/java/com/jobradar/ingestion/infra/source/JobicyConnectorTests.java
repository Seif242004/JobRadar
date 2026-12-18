package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JobicyConnectorTests {

    private static final String BASE = "https://jobicy.com/api/jobs";

    private static Fixtures.FakeHttp twoRegions() {
        return new Fixtures.FakeHttp()
                .fixture(JobicyConnector.url(BASE, 50, "anywhere", "engineering").toString(),
                        "jobicy/anywhere-engineering.json")
                .fixture(JobicyConnector.url(BASE, 50, "emea", "engineering").toString(),
                        "jobicy/emea-engineering.json");
    }

    @Test
    void readsEachRegionOnceAndKeepsOnlyJobsOpenToTheRegion() {
        Fixtures.FakeHttp http = twoRegions();
        JobicyConnector connector = new JobicyConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.of("jobicy:remote-tech", "jobicy", Map.of(
                "geos", "anywhere, emea",
                "industries", "engineering",
                "places", "anywhere, emea, egypt")));

        // The Poland/UK job is left out by `places`; the job listed under both regions is kept once.
        assertThat(postings).extracting(RawPosting::externalId).containsExactly("900001", "900002", "900003");
        assertThat(http.requested).hasSize(2);
        assertThat(postings).allSatisfy(p -> {
            assertThat(p.source()).isEqualTo("jobicy");
            assertThat(p.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
            assertThat(p.channelHint()).isEqualTo(ApplyChannel.WEB);
            assertThat(p.applyUrl()).startsWith("https://jobicy.com/jobs/");
            assertThat(p.description()).endsWith("Source: Jobicy, " + p.applyUrl());
        });

        RawPosting java = postings.get(0);
        assertThat(java.title()).isEqualTo("Junior Backend Engineer (Java & Spring)");
        assertThat(java.companyName()).isEqualTo("Example Cloud");
        assertThat(java.location()).isEqualTo("Anywhere");
        assertThat(java.jobTypeHint()).isEqualTo("Full-Time");
        assertThat(java.postedAt()).isEqualTo(Instant.parse("2026-12-18T07:00:00Z"));
        assertThat(java.description()).contains("Spring Boot").doesNotContain("<p>").doesNotContain("Level:");

        RawPosting intern = postings.get(1);
        assertThat(intern.jobTypeHint()).isEqualTo("Internship");
        assertThat(intern.description()).startsWith("Level: Entry\nSalary: 1500-2000 USD monthly\n");
        assertThat(postings.get(2).location()).isEqualTo("EMEA");
    }

    @Test
    void defaultsToJobsOpenAnywhereInEngineeringAndCapsTheRequests() {
        Fixtures.FakeHttp http = twoRegions();
        List<RawPosting> postings = new JobicyConnector(Fixtures.jsonFetch(http))
                .fetch(Sources.of("jobicy:all", "jobicy", Map.of()));
        assertThat(http.requested).containsExactly(JobicyConnector.url(BASE, 50, "anywhere", "engineering").toString());
        assertThat(postings).hasSize(2);

        // Seven geos asked for: only the first six pairs are requested, so no fixture is missing.
        Fixtures.FakeHttp many = new Fixtures.FakeHttp();
        for (String geo : List.of("g1", "g2", "g3", "g4", "g5", "g6")) {
            many.fixture(JobicyConnector.url(BASE, 50, geo, "engineering").toString(), "jobicy/anywhere-engineering.json");
        }
        new JobicyConnector(Fixtures.jsonFetch(many))
                .fetch(Sources.of("jobicy:many", "jobicy", Map.of("geos", "g1, g2, g3, g4, g5, g6, g7")));
        assertThat(many.requested).hasSize(JobicyConnector.MAX_REQUESTS);
    }

    @Test
    void keywordsFilterOnTheTitle() {
        List<RawPosting> postings = new JobicyConnector(Fixtures.jsonFetch(twoRegions()))
                .fetch(Sources.of("jobicy:ml", "jobicy", Map.of("keywords", "machine learning")));
        assertThat(postings).extracting(RawPosting::externalId).containsExactly("900002");
    }
}
