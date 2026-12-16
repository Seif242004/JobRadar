package com.jobradar.matching.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.RankerGateway;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/** ranker-service (Python): {@code POST /score} with one item per call. */
public class RankerServiceClient implements RankerGateway {

    static final String SERVICE = "ranker-service";

    private final RestClient http;

    public RankerServiceClient(RestClient http) {
        this.http = http;
    }

    @Override
    public Score score(UUID userId, UUID postingId, Map<String, Object> features) {
        ScoreResponse body = Downstream.call(SERVICE, () -> http.post()
                .uri("/score")
                .body(new ScoreRequest(userId, List.of(new Item(postingId, features))))
                .retrieve()
                .body(ScoreResponse.class));
        if (body == null || body.scores() == null) {
            throw new DownstreamException(SERVICE, DownstreamException.ERROR, "no scores");
        }
        return body.scores().stream()
                .filter(s -> postingId.equals(s.postingId()) && s.score() != null && Double.isFinite(s.score()))
                .findFirst()
                .map(s -> new Score(body.model(), s.score()))
                .orElseThrow(() -> new DownstreamException(SERVICE, DownstreamException.ERROR, "no score for " + postingId));
    }

    record ScoreRequest(UUID userId, List<Item> items) {}

    record Item(UUID postingId, Map<String, Object> features) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ScoreResponse(String model, List<ItemScore> scores) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ItemScore(UUID postingId, Double score) {}
}
