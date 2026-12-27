package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HimalayasConnectorTests {

    private static final String URL = "https://himalayas.app/jobs/api/search?country=Egypt&page=1";
    private static final Map<String, Object> EGYPT = Map.of("country", "Egypt", "pages", 3);

    @Test
    void mapsTheRecordedSearchAndKeepsTheTermsRules() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture(URL, "himalayas/search-egypt.json");
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "test-key");

        List<RawPosting> postings = connector.fetch(Sources.of("himalayas:egypt", "himalayas", EGYPT));

        assertThat(postings).hasSize(5);
        assertThat(postings).allSatisfy(p -> {
            assertThat(p.source()).isEqualTo("himalayas");
            // The application link is passed on unchanged, and the source is named in the text.
            assertThat(p.applyUrl()).startsWith("https://himalayas.app/").contains("utm_source=api");
            assertThat(p.description()).contains("Source: Himalayas, https://himalayas.app/");
            assertThat(p.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
            assertThat(p.location()).isEqualTo("Worldwide");
            assertThat(p.postedAt()).isNotNull();
        });
        assertThat(postings.get(0).title()).startsWith("STEM Expert");
        // Fewer than a full page came back, so page 2 was never asked for.
        assertThat(http.requested).hasSize(1);
        assertThat(http.headers.get(0)).containsEntry("Authorization", "Bearer test-key");
    }

    @Test
    void worksWithoutAKeyAndSendsNone() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(URL, "himalayas/search-egypt.json");
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "");

        assertThat(connector.configured()).isTrue();
        assertThat(connector.fetch(Sources.of("himalayas:egypt", "himalayas", EGYPT))).hasSize(5);
        assertThat(http.headers.get(0)).isEmpty();
    }

    @Test
    void narrowsTheSearchAndKeepsOnlyTitlesThatNameAWantedRole() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture("https://himalayas.app/jobs/api/search?country=Egypt"
                + "&seniority=Entry-level&employment_type=Intern&sort=recent&page=1", "himalayas/search-egypt.json");
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "");

        List<RawPosting> postings = connector.fetch(Sources.of("himalayas:egypt-internships", "himalayas",
                Map.of("seniority", "Entry-level", "employmentType", "Intern", "sort", "recent", "keywords", "stem")));

        assertThat(postings).isNotEmpty().allSatisfy(p -> assertThat(p.title()).startsWith("STEM"));
    }

    @Test
    void asksForEachRoleAndKeepsAJobFoundTwiceOnce() {
        String page = "https://himalayas.app/jobs/api/search?country=Egypt&q=%s&page=1";
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture(page.formatted("accountant"), "himalayas/search-egypt.json")
                .fixture(page.formatted("financial+analyst"), "himalayas/search-egypt.json");
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "");

        List<RawPosting> postings = connector.fetch(Sources.of("himalayas:egypt-finance", "himalayas",
                Map.of("country", "Egypt", "queries", "accountant, financial analyst", "pages", 2)));

        assertThat(http.requested).hasSize(2);
        assertThat(postings).hasSize(5);
    }

    @Test
    void leavesOutTitlesWithASkippedWordOrPhrase() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(URL, "himalayas/search-egypt.json");
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "");

        List<RawPosting> postings = connector.fetch(Sources.of("himalayas:egypt", "himalayas",
                Map.of("country", "Egypt", "skipWords", "expert, no such phrase")));

        assertThat(postings).isNotEmpty().noneMatch(p -> p.title().contains("Expert"));
        assertThat(TextFilters.hasWord("Software Engineer, Physics (AI Task Creation)", List.of("task creation"))).isTrue();
        assertThat(TextFilters.hasWord("Content Creation Intern", List.of("task creation", "expert"))).isFalse();
    }
}
