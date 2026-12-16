package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class LeverConnectorTests {

    private static final String BOSTA = "https://api.lever.co/v0/postings/Bosta?mode=json";
    private static final String DEMO = "https://api.lever.co/v0/postings/leverdemo?mode=json";
    private static final String GONE = "https://api.lever.co/v0/postings/gone?mode=json";

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .fixture(BOSTA, "lever/bosta.json")
            .fixture(DEMO, "lever/leverdemo.json")
            .on(GONE, new FetchResponse(404, Fixtures.read("lever/unknown-board-404.json"), null));

    private final LeverConnector connector = new LeverConnector(Fixtures.jsonFetch(http));

    private List<RawPosting> fetch(String token, String company) {
        return connector.fetch(Sources.board("lever", token, company));
    }

    private RawPosting dataEngineer() {
        return fetch("Bosta", "Bosta").stream()
                .filter(p -> p.title().equals("Senior Data Engineer"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void mapsARecordedEgyptianBoard() {
        // The board token keeps its case: "bosta" answers 404 on Lever.
        assertThat(fetch("Bosta", "Bosta")).hasSize(3);
        RawPosting dataEngineer = dataEngineer();
        assertThat(dataEngineer.source()).isEqualTo("lever");
        assertThat(dataEngineer.externalId()).isEqualTo("002239d4-d595-468f-8a2b-de9b6f3ff549");
        assertThat(dataEngineer.companyName()).isEqualTo("Bosta");
        assertThat(dataEngineer.location()).isEqualTo("Cairo");
        assertThat(dataEngineer.remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
        assertThat(dataEngineer.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(dataEngineer.applyUrl())
                .isEqualTo("https://jobs.lever.co/Bosta/002239d4-d595-468f-8a2b-de9b6f3ff549/apply");
        assertThat(dataEngineer.deadline()).isNull();
        // createdAt 1779712377363 (epoch milliseconds)
        assertThat(dataEngineer.postedAt()).isEqualTo(Instant.ofEpochMilli(1779712377363L));
    }

    @Test
    void descriptionJoinsTheIntroTheListsAndTheClosingText() {
        assertThat(dataEngineer().description())
                .startsWith("About Bosta:")
                .contains("Job Responsibilities", "Job Qualifications", "Thank you for considering Bosta")
                .doesNotContain("<li>", "</li>");
    }

    @Test
    void unspecifiedWorkplaceTypeBecomesNull() {
        assertThat(fetch("leverdemo", "Lever Demo")).extracting(RawPosting::title, RawPosting::remotePolicy)
                .containsExactlyInAnyOrder(
                        tuple("Customer Success Manager", RemotePolicy.HYBRID),
                        tuple("Senior Software Developer, Platform", RemotePolicy.REMOTE),
                        tuple("Stephanie Test Posting A", null));
    }

    @Test
    void aBoardThatNoLongerExistsFailsItsRun() {
        assertThatThrownBy(() -> fetch("gone", "Gone")).isInstanceOf(SourceFetchException.class);
        assertThat(http.requested).containsExactly(GONE);
    }
}
