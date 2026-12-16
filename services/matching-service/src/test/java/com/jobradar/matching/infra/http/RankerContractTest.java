package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.matching.ContractFixtures;
import com.jobradar.matching.domain.Features;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * {@code POST /score}: the request matching sends is pinned to its own {@code score-request.json}
 * (which the ranker's tests post to its real endpoint), and the answer is the ranker's own
 * {@code score-response.json}.
 */
class RankerContractTest {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    @Test
    void matchingSendsTheDocumentedFeatureVectorAndReadsTheRankersAnswer() {
        var builder = RestClient.builder().baseUrl("http://ranker");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ranker/score"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json(ContractFixtures.own("score-request.json"), JsonCompareMode.STRICT))
                .andRespond(withSuccess(ContractFixtures.ranker("score-response.json"), MediaType.APPLICATION_JSON));
        var features = new Features(0.9, 0.66, 1.0, 1.0, 1.0, 0.0, 0.8, 1.5, 3200.0, null).toMap();

        var score = new RankerServiceClient(builder.build()).score(USER, POSTING, features);

        assertThat(score.model()).isEqualTo("heuristic-v1");
        assertThat(score.score()).isEqualTo(0.73);
    }
}
