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

class RemoteOkConnectorTests {

    private static Fixtures.FakeHttp feed() {
        return new Fixtures.FakeHttp().fixture("https://remoteok.com/api", "remoteok/api.json");
    }

    @Test
    void keepsSoftwareJobsOpenToTheRegionAndLinksBack() {
        Fixtures.FakeHttp http = feed();
        List<RawPosting> postings = new RemoteOkConnector(Fixtures.jsonFetch(http))
                .fetch(Sources.of("remoteok:remote-tech", "remoteok", Map.of(
                        "keywords", "backend, react, developer, engineer",
                        "places", "worldwide, anywhere, emea, egypt")));

        // Left out: the legal notice, the US-only job and the sales job; a blank location counts as open.
        assertThat(postings).extracting(RawPosting::externalId).containsExactly("1200001", "1200003");
        assertThat(http.requested).hasSize(1);
        assertThat(postings).allSatisfy(p -> {
            assertThat(p.source()).isEqualTo("remoteok");
            assertThat(p.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
            assertThat(p.channelHint()).isEqualTo(ApplyChannel.WEB);
            assertThat(p.applyUrl()).startsWith("https://remoteOK.com/remote-jobs/");
            assertThat(p.description()).endsWith("Source: Remote OK, " + p.applyUrl());
        });

        RawPosting go = postings.get(0);
        assertThat(go.title()).isEqualTo("Backend Engineer (Go)");
        assertThat(go.companyName()).isEqualTo("Example Labs");
        assertThat(go.location()).isEqualTo("Worldwide");
        assertThat(go.postedAt()).isEqualTo(Instant.ofEpochSecond(1797511240));
        assertThat(go.description())
                .startsWith("Salary: 60000-90000 USD yearly\n")
                .contains("We\u2019re building payment rails")
                .doesNotContain("mention the word")
                .doesNotContain("RMTAu");
    }

    @Test
    void withoutFiltersKeepsEveryJob() {
        List<RawPosting> postings = new RemoteOkConnector(Fixtures.jsonFetch(feed()))
                .fetch(Sources.of("remoteok:all", "remoteok", Map.of()));
        assertThat(postings).hasSize(4);
    }

    @Test
    void repairsOnlyTextThatWasDecodedTwice() {
        assertThat(RemoteOkConnector.repairMojibake("don\u00e2\u0080\u0099t")).isEqualTo("don\u2019t");
        assertThat(RemoteOkConnector.repairMojibake("caf\u00c3\u00a9")).isEqualTo("caf\u00e9");
        // Correct text is left alone, including Latin-1 text that is not valid UTF-8 bytes.
        assertThat(RemoteOkConnector.repairMojibake("don\u2019t")).isEqualTo("don\u2019t");
        assertThat(RemoteOkConnector.repairMojibake("M\u00e2con")).isEqualTo("M\u00e2con");
        assertThat(RemoteOkConnector.repairMojibake("\u00e2 \u0627\u0644\u0642\u0627\u0647\u0631\u0629"))
                .isEqualTo("\u00e2 \u0627\u0644\u0642\u0627\u0647\u0631\u0629");
        assertThat(RemoteOkConnector.repairMojibake(null)).isNull();
    }
}
