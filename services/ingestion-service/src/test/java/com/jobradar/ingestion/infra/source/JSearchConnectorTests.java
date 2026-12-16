package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JSearchConnectorTests {

    private static final String URL = "https://jsearch.p.rapidapi.com/search?query=software+engineer+in+Egypt&page=1"
            + "&num_pages=1&country=eg&date_posted=week";

    @Test
    void mapsGoogleForJobsResultsAndPrefersTheEmployersOwnApplyLink() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(URL, "jsearch/search.json");
        var connector = new JSearchConnector(Fixtures.jsonFetch(http), "test-key", null);

        List<RawPosting> postings = connector.fetch(
                Sources.of("jsearch:egypt-software", "jsearch", Map.of("query", "software engineer in Egypt")));

        assertThat(postings).hasSize(2);
        RawPosting backend = postings.get(0);
        assertThat(backend.source()).isEqualTo("jsearch");
        assertThat(backend.companyName()).isEqualTo("Nile Payments");
        assertThat(backend.location()).isEqualTo("Cairo, Cairo Governorate, Egypt");
        assertThat(backend.applyUrl()).isEqualTo("https://careers.nilepay.example/jobs/42");
        assertThat(backend.description()).endsWith("Found on LinkedIn via Google for Jobs.");
        assertThat(backend.postedAt()).isEqualTo(Instant.parse("2026-12-13T08:00:00Z"));
        assertThat(postings.get(1).remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(postings.get(1).location()).isEqualTo("Alexandria, EG");
        assertThat(http.headers.get(0)).containsEntry("X-RapidAPI-Key", "test-key")
                .containsEntry("X-RapidAPI-Host", "jsearch.p.rapidapi.com");
    }

    @Test
    void aStudentSearchAsksOnlyForInternshipsAndPartTimeRoles() {
        String url = "https://jsearch.p.rapidapi.com/search?query=software+intern+in+Egypt&page=1"
                + "&num_pages=1&country=eg&date_posted=week&employment_types=INTERN%2CPARTTIME";
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(url, "jsearch/search.json");
        var connector = new JSearchConnector(Fixtures.jsonFetch(http), "test-key", null);

        List<RawPosting> postings = connector.fetch(Sources.of("jsearch:egypt-internships", "jsearch",
                Map.of("query", "software intern in Egypt", "employmentTypes", "INTERN, PARTTIME")));

        assertThat(postings).hasSize(2);
    }

    @Test
    void withoutAKeyTheSourceIsSkipped() {
        var connector = new JSearchConnector(Fixtures.jsonFetch(new Fixtures.FakeHttp()), " ", null);

        assertThat(connector.configured()).isFalse();
        assertThat(connector.fetch(Sources.of("jsearch:x", "jsearch", Map.of("query", "x")))).isEmpty();
    }
}
