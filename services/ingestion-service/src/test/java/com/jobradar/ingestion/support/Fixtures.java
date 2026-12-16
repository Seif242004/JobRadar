package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.JsonFetch;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Serves the recorded responses in {@code src/test/resources/fixtures} instead of the network. */
public final class Fixtures {

    private Fixtures() {}

    /** The content of {@code fixtures/<path>}. */
    public static String read(String path) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/fixtures/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A JsonFetch over {@code http} whose rate limiter never waits. */
    public static JsonFetch jsonFetch(HttpFetcher http) {
        return new JsonFetch(http, noWaitLimiter(), JsonMapper.builder().build());
    }

    public static HostRateLimiter noWaitLimiter() {
        return new HostRateLimiter(Clock.systemUTC(), duration -> {});
    }

    /** An {@link HttpFetcher} that answers exact URLs with canned responses and records every call. */
    public static final class FakeHttp implements HttpFetcher {

        private final Map<String, FetchResponse> responses = new LinkedHashMap<>();
        public final List<String> requested = new ArrayList<>();
        public final List<Map<String, String>> headers = new ArrayList<>();

        public FakeHttp on(String url, FetchResponse response) {
            responses.put(url, response);
            return this;
        }

        /** Answers {@code url} with HTTP 200 and the fixture at {@code fixturePath}. */
        public FakeHttp fixture(String url, String fixturePath) {
            return on(url, FetchResponse.ok(read(fixturePath)));
        }

        @Override
        public synchronized FetchResponse get(URI uri, Map<String, String> requestHeaders) {
            requested.add(uri.toString());
            headers.add(requestHeaders);
            FetchResponse response = responses.get(uri.toString());
            if (response == null) {
                // A test that reaches for an unplanned URL fails here instead of going online.
                throw new SourceFetchException("No fixture for " + uri);
            }
            return response;
        }
    }
}
