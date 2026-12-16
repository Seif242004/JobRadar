package com.jobradar.tailoring.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.Posting;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class IngestionServiceClientTest {

    private static final UUID POSTING = UUID.fromString("0193e0a0-0000-7000-8000-0000000000f1");
    private static final String URL = "http://ingestion/internal/postings/" + POSTING;

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ingestion");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final IngestionServiceClient client = new IngestionServiceClient(builder.build());

    @Test
    void mapsThePosting() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"id":"%s","title":"Backend Intern","companyName":"Initech","location":"Cairo",
                 "description":"Java and Spring","closedAt":"2026-12-01T00:00:00Z","skills":["Java"]}
                """.formatted(POSTING), MediaType.APPLICATION_JSON));

        Posting posting = client.find(POSTING).orElseThrow();

        assertThat(posting.title()).isEqualTo("Backend Intern");
        assertThat(posting.companyName()).isEqualTo("Initech");
        assertThat(posting.closedAt()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
        assertThat(posting.closed()).isTrue();
    }

    @Test
    void anUnknownPostingIsEmpty() {
        server.expect(requestTo(URL)).andRespond(withResourceNotFound());
        assertThat(client.find(POSTING)).isEmpty();
    }

    @Test
    void aServerErrorIsADownstreamError() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> client.find(POSTING)).isInstanceOfSatisfying(DownstreamException.class,
                e -> assertThat(e.reason()).isEqualTo(DownstreamException.ERROR));
    }
}
