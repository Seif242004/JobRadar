package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withGatewayTimeout;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.matching.application.port.DownstreamException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class IngestionAndRankerClientTest {

    private final UUID postingId = UUID.randomUUID();

    @Test
    void aPostingIsReadWithItsTrustAndDeadline() {
        var builder = RestClient.builder().baseUrl("http://ingestion");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ingestion/internal/postings/" + postingId)).andRespond(withSuccess("""
                {"id":"%s","source":"greenhouse","companyName":"Acme","title":"Backend Intern","location":"Cairo",
                 "remotePolicy":"HYBRID","description":"Java","firstSeenAt":"2026-11-10T10:00:00Z",
                 "deadline":"2026-11-20T00:00:00Z","trust":{"score":0.8,"signals":[]}}
                """.formatted(postingId), MediaType.APPLICATION_JSON));

        var posting = new IngestionServiceClient(builder.build()).find(postingId).orElseThrow();

        assertThat(posting.trustScore()).isEqualTo(0.8);
        assertThat(posting.deadline()).isEqualTo(Instant.parse("2026-11-20T00:00:00Z"));
        assertThat(posting.descriptionLength()).isEqualTo(4);
    }

    @Test
    void aPostingIngestionDoesNotKnowIsEmpty() {
        var builder = RestClient.builder().baseUrl("http://ingestion");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ingestion/internal/postings/" + postingId)).andRespond(withResourceNotFound());

        assertThat(new IngestionServiceClient(builder.build()).find(postingId)).isEmpty();
    }

    @Test
    void theRankerScoresOneItemWithItsFeatures() {
        var builder = RestClient.builder().baseUrl("http://ranker");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ranker/score"))
                .andExpect(jsonPath("$.items[0].postingId").value(postingId.toString()))
                .andExpect(jsonPath("$.items[0].features.embeddingFit").value(0.8))
                .andRespond(withSuccess("{\"model\":\"lgbm-3\",\"scores\":[{\"postingId\":\"" + postingId
                        + "\",\"score\":0.73}]}", MediaType.APPLICATION_JSON));

        var score = new RankerServiceClient(builder.build()).score(UUID.randomUUID(), postingId, Map.of("embeddingFit", 0.8));

        assertThat(score.model()).isEqualTo("lgbm-3");
        assertThat(score.score()).isEqualTo(0.73);
    }

    @Test
    void aRankerAnswerWithoutThisPostingIsAnError() {
        var builder = RestClient.builder().baseUrl("http://ranker");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ranker/score"))
                .andRespond(withSuccess("{\"model\":\"m\",\"scores\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> new RankerServiceClient(builder.build()).score(UUID.randomUUID(), postingId, Map.of()))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.tag()).isEqualTo("ranker-service:error"));
    }

    @Test
    void aSlowRankerIsUnavailable() {
        var builder = RestClient.builder().baseUrl("http://ranker");
        MockRestServiceServer.bindTo(builder).build().expect(requestTo("http://ranker/score")).andRespond(withGatewayTimeout());

        assertThatThrownBy(() -> new RankerServiceClient(builder.build()).score(UUID.randomUUID(), postingId, Map.of()))
                .isInstanceOfSatisfying(DownstreamException.class, e -> assertThat(e.reason()).isEqualTo("unavailable"));
    }
}
