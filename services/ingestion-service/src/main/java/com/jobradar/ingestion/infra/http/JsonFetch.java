package com.jobradar.ingestion.infra.http;

import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import java.net.URI;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GET + JSON parse for the documented public APIs the connectors read, with the per-host rate
 * limit and the error handling every connector needs.
 */
public class JsonFetch {

    private final HttpFetcher http;
    private final HostRateLimiter limiter;
    private final JsonMapper json;

    public JsonFetch(HttpFetcher http, HostRateLimiter limiter, JsonMapper json) {
        this.http = http;
        this.limiter = limiter;
        this.json = json;
    }

    /**
     * @param label     names the source in errors
     * @param perMinute the source's request budget for the URI's host
     * @throws SourceRateLimitedException on HTTP 429
     * @throws SourceFetchException       on any other non-2xx status or a body that is not JSON
     */
    public JsonNode get(String label, URI uri, int perMinute) {
        return get(label, uri, Map.of(), perMinute);
    }

    public JsonNode get(String label, URI uri, Map<String, String> headers, int perMinute) {
        FetchResponse response = send(label, uri, headers, perMinute);
        if (!response.isSuccess()) {
            throw new SourceFetchException(label + " answered HTTP " + response.status() + " for " + uri.getPath());
        }
        return parse(label, uri, response);
    }

    /** GET for the boards that answer XML or HTML: the body as text, with the same rate limit and errors. */
    public String text(String label, URI uri, int perMinute) {
        FetchResponse response = send(label, uri, Map.of(), perMinute);
        if (!response.isSuccess()) {
            throw new SourceFetchException(label + " answered HTTP " + response.status() + " for " + uri.getPath());
        }
        return response.body();
    }

    /** Like {@link #get}, but a 404 is "no such thing" (an unknown job ID) rather than an error. */
    public java.util.Optional<JsonNode> find(String label, URI uri, int perMinute) {
        FetchResponse response = send(label, uri, Map.of(), perMinute);
        if (response.status() == 404) {
            return java.util.Optional.empty();
        }
        if (!response.isSuccess()) {
            throw new SourceFetchException(label + " answered HTTP " + response.status() + " for " + uri.getPath());
        }
        return java.util.Optional.of(parse(label, uri, response));
    }

    private FetchResponse send(String label, URI uri, Map<String, String> headers, int perMinute) {
        limiter.acquire(uri.getHost(), perMinute);
        FetchResponse response = http.get(uri, headers);
        if (response.status() == 429) {
            throw new SourceRateLimitedException(label, response.retryAfter());
        }
        return response;
    }

    private JsonNode parse(String label, URI uri, FetchResponse response) {
        try {
            return json.readTree(response.body());
        } catch (JacksonException e) {
            throw new SourceFetchException(label + " sent a body that is not JSON for " + uri.getPath(), e);
        }
    }
}
