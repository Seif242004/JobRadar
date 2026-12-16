package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AshbyConnectorTests {

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .fixture("https://api.ashbyhq.com/posting-api/job-board/thndr", "ashby/thndr.json");
    private final AshbyConnector connector = new AshbyConnector(Fixtures.jsonFetch(http));

    @Test
    void mapsARecordedEgyptianBoard() {
        List<RawPosting> postings = connector.fetch(Sources.board("ashby", "thndr", "Thndr"));

        assertThat(postings).hasSize(3);
        RawPosting devops = postings.get(0);
        assertThat(devops.source()).isEqualTo("ashby");
        assertThat(devops.externalId()).isEqualTo("706a3396-c21e-4803-8648-f6e590e41b08");
        assertThat(devops.companyName()).isEqualTo("Thndr");
        assertThat(devops.title()).isEqualTo("Senior DevOps/Infrastructure Engineer");
        assertThat(devops.location()).isEqualTo("Cairo Office");
        assertThat(devops.remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
        assertThat(devops.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(devops.applyUrl())
                .isEqualTo("https://jobs.ashbyhq.com/thndr/706a3396-c21e-4803-8648-f6e590e41b08/application");
        assertThat(devops.description()).startsWith("ABOUT THE ROLE");
        assertThat(devops.postedAt()).isEqualTo(Instant.parse("2026-11-08T13:59:29.107Z"));
        assertThat(postings.get(2).remotePolicy()).isEqualTo(RemotePolicy.ONSITE);
    }

    @Test
    void aPastedJobLinkIsFoundOnItsBoard() {
        RawPosting job = connector.fetchJob(new AtsJobRef("ashby", "thndr", "706A3396-C21E-4803-8648-F6E590E41B08"), 0)
                .orElseThrow();

        assertThat(job.title()).isEqualTo("Senior DevOps/Infrastructure Engineer");
        assertThat(connector.fetchJob(new AtsJobRef("ashby", "thndr", "no-such-job"), 0)).isEmpty();
    }
}
