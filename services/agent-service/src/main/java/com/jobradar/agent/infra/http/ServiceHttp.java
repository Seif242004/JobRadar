package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.DownstreamException;
import java.io.IOException;
import java.net.URI;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON calls to one JobRadar service, with that service's failures turned into {@link DownstreamException}
 * (status and the problem's detail), which tools hand back to the model as a failed result.
 */
final class ServiceHttp {

    private final String service;
    private final RestClient http;
    private final JsonMapper json;

    ServiceHttp(String service, RestClient http, JsonMapper json) {
        this.service = service;
        this.http = http;
        this.json = json;
    }

    JsonNode get(Function<UriBuilder, URI> uri) {
        return call(() -> http.get().uri(uri).accept(MediaType.APPLICATION_JSON).retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> fail(res))
                .body(JsonNode.class));
    }

    JsonNode post(Function<UriBuilder, URI> uri, JsonNode body) {
        return post(uri, body, headers -> { });
    }

    JsonNode post(Function<UriBuilder, URI> uri, JsonNode body, Consumer<HttpHeaders> headers) {
        return call(() -> http.post().uri(uri).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON).headers(headers).body(body).retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> fail(res))
                .body(JsonNode.class));
    }

    private JsonNode call(java.util.function.Supplier<JsonNode> request) {
        try {
            JsonNode body = request.get();
            return body == null ? json.createObjectNode() : body;
        } catch (ResourceAccessException e) {
            throw new DownstreamException(service, 0, service + " could not be reached", e);
        }
    }

    private void fail(ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String detail = "HTTP " + status;
        try {
            JsonNode problem = json.readTree(response.getBody());
            if (problem != null && problem.path("detail").isString()) {
                detail = problem.get("detail").asString();
            } else if (problem != null && problem.path("title").isString()) {
                detail = problem.get("title").asString();
            }
        } catch (JacksonException | IOException e) {
            // Not a problem document; the status is the detail.
        }
        throw new DownstreamException(service, status, detail);
    }
}
