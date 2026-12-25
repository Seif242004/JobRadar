package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WorkableSearchConnectorTests {

    private static final String EGYPT = "https://jobs.workable.com/api/v1/jobs?location=Egypt";
    private static final SourceDefinition SOURCE = Sources.of("workable:egypt", "workable", Map.of("locations", "Egypt"));

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(EGYPT, "workable/search-egypt.json");
    private final WorkableSearchConnector connector = new WorkableSearchConnector(Fixtures.jsonFetch(http));

    @Test
    void mapsTheRecordedEgyptSearch() {
        List<RawPosting> postings = connector.fetch(SOURCE);

        assertThat(postings).hasSize(6);
        RawPosting backend = postings.stream()
                .filter(p -> p.externalId().equals("3d07e14c-a528-4686-b015-97f57eefb84f"))
                .findFirst()
                .orElseThrow();
        assertThat(backend.source()).isEqualTo("workable");
        assertThat(backend.companyName()).isEqualTo("Foodics");
        assertThat(backend.title()).isEqualTo("Senior Software Engineer PAY (Back-End)");
        assertThat(backend.location()).isEqualTo("Cairo, Egypt");
        assertThat(backend.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(backend.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(backend.applyUrl())
                .isEqualTo("https://jobs.workable.com/view/8x7fzQEsUfPyyeiSWmYKqk/"
                        + "remote-senior-software-engineer-pay-(back-end)-in-cairo-at-foodics");
        assertThat(backend.postedAt()).isEqualTo(Instant.parse("2026-11-10T11:01:20.785Z"));
        assertThat(backend.description()).isNotBlank().doesNotContain("<p>", "</p>");
    }

    @Test
    void mapsWorkplaceValuesAndACountryOnlyLocation() {
        assertThat(connector.fetch(SOURCE))
                .extracting(RawPosting::companyName, RawPosting::location, RawPosting::remotePolicy)
                .contains(
                        tuple("Nawy Real Estate", "New Cairo City, Egypt", RemotePolicy.ONSITE),
                        tuple("Advansys", "Nasr City, Egypt", RemotePolicy.HYBRID),
                        // city is "" in the response
                        tuple("BlackStone eIT", "Egypt", RemotePolicy.REMOTE));
    }

    @Test
    void makesOneRequestPerLocationAndNeverClosesWhatASearchDoesNotShow() {
        connector.fetch(SOURCE);

        assertThat(http.requested).containsExactly(EGYPT);
        assertThat(connector.completeListing()).isFalse();
    }

    @Test
    void theRecordedRateLimitAnswerBecomesABackOffNotARetry() {
        http.on(EGYPT, new FetchResponse(429, Fixtures.read("workable/rate-limit-429.json"), Duration.ofSeconds(80921)));

        assertThatThrownBy(() -> connector.fetch(SOURCE))
                .isInstanceOfSatisfying(SourceRateLimitedException.class, e -> assertThat(e.retryAfter()).hasSeconds(80921));
        assertThat(http.requested).hasSize(1);
    }

    @Test
    void asksForEachQueryFollowsItsPagesAndKeepsAJobFoundTwiceOnce() {
        http.on(EGYPT + "&query=software", FetchResponse.ok(page("tok/1==", "a", "Software Engineer")))
                .on(EGYPT + "&query=software&pageToken=tok%2F1%3D%3D", FetchResponse.ok(page("tok2", "b", "Accountant")))
                .on(EGYPT + "&query=AI", FetchResponse.ok(page(null, "a", "Software Engineer")));

        List<RawPosting> postings = connector.fetch(Sources.of("workable:egypt-tech", "workable",
                Map.of("locations", "Egypt", "queries", "software, AI", "pages", 2, "keywords", "software, ai")));

        assertThat(postings).extracting(RawPosting::externalId).containsExactly("a");
        assertThat(http.requested).hasSize(3);
    }

    @Test
    void keepsWhatItReadBeforeARefusal() {
        http.on(EGYPT + "&query=intern", FetchResponse.ok(page(null, "a", "Backend Intern")))
                .on(EGYPT + "&query=junior", new FetchResponse(429, "Too many requests.", Duration.ofHours(1)));

        assertThat(connector.fetch(Sources.of("workable:egypt", "workable",
                Map.of("locations", "Egypt", "queries", "intern, junior")))).hasSize(1);
    }

    private static String page(String next, String id, String title) {
        return """
                {"nextPageToken": %s, "jobs": [{"id": "%s", "title": "%s", "state": "published",
                  "location": {"city": "Cairo", "countryName": "Egypt"}, "company": {"title": "Acme"}}]}
                """.formatted(next == null ? "null" : "\"" + next + "\"", id, title);
    }
}
