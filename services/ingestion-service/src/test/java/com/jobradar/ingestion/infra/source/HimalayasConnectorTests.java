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

    private static final Map<String, Object> EGYPT = Map.of("country", "Egypt", "pages", 3);

    @Test
    void mapsTheRecordedSearchAndKeepsTheTermsRules() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture(HimalayasConnector.pageUrl("Egypt", 1).toString(), "himalayas/search-egypt.json");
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
    void withoutAKeyItIsNotConfiguredAndRequestsNothing() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp();
        HimalayasConnector connector = new HimalayasConnector(Fixtures.jsonFetch(http), "");

        assertThat(connector.configured()).isFalse();
        assertThat(connector.fetch(Sources.of("himalayas:egypt", "himalayas", EGYPT))).isEmpty();
        assertThat(http.requested).isEmpty();
    }
}
