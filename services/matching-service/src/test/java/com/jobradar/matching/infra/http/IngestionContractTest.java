package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.matching.ContractFixtures;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Reads ingestion-service's real {@code GET /internal/postings/{id}} answer (its contract fixture). */
class IngestionContractTest {

    private static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    @Test
    void ingestionsPostingIsReadWithItsTrustVerdict() {
        var builder = RestClient.builder().baseUrl("http://ingestion");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ingestion/internal/postings/" + POSTING))
                .andRespond(withSuccess(ContractFixtures.read("ingestion-service", "internal-posting.json"),
                        MediaType.APPLICATION_JSON));

        var posting = new IngestionServiceClient(builder.build()).find(POSTING).orElseThrow();

        assertThat(posting.id()).isEqualTo(POSTING);
        assertThat(posting.title()).isEqualTo("Junior Backend Engineer");
        assertThat(posting.companyName()).isEqualTo("Instabug");
        assertThat(posting.remotePolicy()).isEqualTo("HYBRID");
        assertThat(posting.level()).isEqualTo("JUNIOR");
        assertThat(posting.jobType()).isEqualTo("FULL_TIME");
        assertThat(posting.source()).isEqualTo("greenhouse");
        assertThat(posting.deadline()).isEqualTo(Instant.parse("2026-12-31T21:59:59Z"));
        assertThat(posting.postedAt()).isEqualTo(Instant.parse("2026-12-14T08:00:00Z"));
        assertThat(posting.firstSeenAt()).isEqualTo(Instant.parse("2026-12-14T09:30:00Z"));
        assertThat(posting.closedAt()).isNull();
        assertThat(posting.trustScore()).isEqualTo(0.4);
        assertThat(posting.lowTrust()).isTrue();
        assertThat(posting.trustFlags()).containsExactly("PAY_TO_APPLY");
    }
}
