package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.MatchingApi;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** matching-service's user-facing API; the starter's interceptor forwards the user's own token. */
public final class HttpMatchingApi implements MatchingApi {

    private final ServiceHttp http;
    private final JsonMapper json;

    public HttpMatchingApi(RestClient client, JsonMapper json) {
        this.http = new ServiceHttp("matching-service", client, json);
        this.json = json;
    }

    @Override
    public JsonNode search(String query, int limit) {
        return http.get(u -> u.path("/search/semantic").queryParam("q", query).queryParam("limit", limit).build());
    }

    @Override
    public JsonNode listMatches(String band, int limit) {
        return http.get(u -> {
            u.path("/matches").queryParam("limit", limit);
            if (band != null) {
                u.queryParam("band", band);
            }
            return u.build();
        });
    }

    @Override
    public JsonNode match(UUID postingId) {
        return http.get(u -> u.path("/matches/{postingId}").build(postingId));
    }

    @Override
    public JsonNode recordFeedback(UUID postingId, String kind) {
        return http.post(u -> u.path("/matches/{postingId}/feedback").build(postingId),
                json.createObjectNode().put("kind", kind));
    }
}
