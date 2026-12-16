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

class RemotiveConnectorTests {

    private static final String FEED = "https://remotive.com/api/remote-jobs";

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture(FEED, "remotive/remote-jobs.json");
    private final RemotiveConnector connector = new RemotiveConnector(Fixtures.jsonFetch(http));

    private List<RawPosting> fetch() {
        return connector.fetch(Sources.of("remotive:all", "remotive", Map.of("maxRunsPerDay", 4)));
    }

    @Test
    void mapsTheRecordedFeed() {
        List<RawPosting> postings = fetch();

        assertThat(postings).hasSize(13);
        RawPosting backend = postings.stream().filter(p -> p.externalId().equals("2091135")).findFirst().orElseThrow();
        assertThat(backend.source()).isEqualTo("remotive");
        assertThat(backend.companyName()).isEqualTo("Lemon.io");
        assertThat(backend.title()).isEqualTo("Senior Back-end Developer");
        assertThat(backend.location()).isEqualTo("Europe, USA, Canada, Australia, Singapore, Mexico, Saudi Arabia");
        assertThat(backend.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(backend.description()).isNotBlank().doesNotContain("<p", "</p>");
        // publication_date 2026-10-27T12:56:13, no offset: read as UTC
        assertThat(backend.postedAt()).isEqualTo(Instant.parse("2026-10-27T12:56:13Z"));
    }

    @Test
    void linksBackToRemotiveAsItsTermsRequire() {
        assertThat(fetch()).allSatisfy(posting -> {
            assertThat(posting.source()).isEqualTo("remotive");
            assertThat(posting.channelHint()).isEqualTo(ApplyChannel.WEB);
            assertThat(posting.applyUrl()).startsWith("https://remotive.com/remote-jobs/");
        });
    }

    @Test
    void oneRequestPerRun() {
        fetch();

        assertThat(http.requested).containsExactly(FEED);
    }
}
