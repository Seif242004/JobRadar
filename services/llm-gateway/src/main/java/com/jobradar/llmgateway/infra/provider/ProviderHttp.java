package com.jobradar.llmgateway.infra.provider;

import com.jobradar.llmgateway.application.port.ProviderException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON over HTTP for adapters, on the JDK client. Deliberately not Spring's {@code RestClient.Builder}: the
 * starter adds the caller's bearer token to every client built from it, and a user's JobRadar token must
 * never be sent to an LLM provider.
 *
 * <p>Maps transport failures and error statuses to {@link ProviderException}. Error bodies are reduced to
 * the provider's own short message, because they can echo the prompt.
 */
public final class ProviderHttp {

    private static final int MAX_DETAIL = 200;

    private final String provider;
    private final HttpClient client;
    private final JsonMapper json;
    private final Duration timeout;

    public ProviderHttp(String provider, String baseUrl, JsonMapper json, Duration timeout) {
        this.provider = provider;
        this.json = json;
        this.timeout = timeout;
        // Local model servers (Ollama, vLLM, LM Studio) speak plain HTTP/1.1 and mishandle h2c upgrades.
        HttpClient.Version version = baseUrl != null && baseUrl.startsWith("https:")
                ? HttpClient.Version.HTTP_2 : HttpClient.Version.HTTP_1_1;
        this.client = HttpClient.newBuilder()
                .version(version)
                .connectTimeout(Duration.ofSeconds(Math.min(10, Math.max(1, timeout.toSeconds()))))
                .proxy(ProxySelector.getDefault())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public JsonMapper json() {
        return json;
    }

    public JsonNode postJson(URI uri, Map<String, String> headers, Object body) {
        HttpResponse<String> response = send(request(uri, headers, body, "application/json"),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw ProviderException.fromStatus(provider, response.statusCode(), detail(response.body()));
        }
        try {
            return json.readTree(response.body());
        } catch (RuntimeException e) {
            throw ProviderException.protocol(provider, "answered with malformed JSON");
        }
    }

    /**
     * Sends the request and returns the body line by line (for SSE and NDJSON streams). Error statuses are
     * thrown here, before the caller has seen anything, so the router can still fall back.
     */
    public Stream<String> postForLines(URI uri, Map<String, String> headers, Object body, String accept) {
        HttpResponse<Stream<String>> response = send(request(uri, headers, body, accept), HttpResponse.BodyHandlers.ofLines());
        if (response.statusCode() / 100 != 2) {
            String errorBody;
            try (Stream<String> lines = response.body()) {
                errorBody = lines.limit(50).collect(Collectors.joining("\n"));
            }
            throw ProviderException.fromStatus(provider, response.statusCode(), detail(errorBody));
        }
        return response.body();
    }

    public JsonNode parse(String line) {
        try {
            return json.readTree(line);
        } catch (RuntimeException e) {
            throw ProviderException.protocol(provider, "streamed malformed JSON");
        }
    }

    private HttpRequest request(URI uri, Map<String, String> headers, Object body, String accept) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        headers.forEach(builder::header);
        return builder.build();
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        try {
            return client.send(request, handler);
        } catch (HttpConnectTimeoutException e) {
            throw new ProviderException(provider, ProviderException.Kind.CONNECTION, 0, provider + " connect timeout", e);
        } catch (HttpTimeoutException e) {
            throw new ProviderException(provider, ProviderException.Kind.TIMEOUT, 0, provider + " timed out", e);
        } catch (ConnectException e) {
            throw new ProviderException(provider, ProviderException.Kind.CONNECTION, 0, provider + " is unreachable", e);
        } catch (IOException e) {
            throw new ProviderException(provider, ProviderException.Kind.CONNECTION, 0,
                    provider + " connection failed: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException(provider, ProviderException.Kind.CONNECTION, 0, provider + " call interrupted", e);
        }
    }

    /** The provider's own error message (error.message, message, error, detail), shortened. */
    String detail(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String message = null;
        try {
            JsonNode root = json.readTree(body);
            if (root.isArray() && !root.isEmpty()) {
                root = root.get(0);
            }
            for (JsonNode candidate : new JsonNode[] {root.path("error").path("message"), root.path("message"),
                    root.path("error"), root.path("detail")}) {
                if (candidate.isString() && !candidate.asString().isBlank()) {
                    message = candidate.asString();
                    break;
                }
            }
        } catch (RuntimeException e) {
            // Not JSON (an HTML error page from a proxy, for example): say nothing rather than echo it.
        }
        if (message == null) {
            return "";
        }
        String oneLine = message.replaceAll("\\s+", " ").trim();
        return oneLine.length() > MAX_DETAIL ? oneLine.substring(0, MAX_DETAIL) + "…" : oneLine;
    }
}
