package com.jobradar.ingestion.infra.http;

import com.jobradar.ingestion.application.port.SourceFetchException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** {@link HttpFetcher} on the JDK's HTTP client: no extra dependency, honours the JVM proxy settings. */
public class JdkHttpFetcher implements HttpFetcher {

    /** Identifies the bot honestly to every source, with a link to what it is; carries no personal data. */
    public static final String USER_AGENT = "JobRadarBot/2.0 (+https://github.com/Seif242004/JobRadar)";

    /** Job pages and feeds are far below this; a larger body is not something we want to hold in memory. */
    static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

    private final HttpClient client;
    private final Duration readTimeout;

    /**
     * @param followRedirects false for fetching user-supplied URLs, whose redirects the caller must
     *                        vet hop by hop (a redirect may point into our own network)
     */
    public JdkHttpFetcher(Duration connectTimeout, Duration readTimeout, boolean followRedirects) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(followRedirects ? HttpClient.Redirect.NORMAL : HttpClient.Redirect.NEVER)
                .build();
        this.readTimeout = readTimeout;
    }

    @Override
    public FetchResponse get(URI uri, Map<String, String> headers) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(readTimeout)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/html;q=0.9, */*;q=0.5");
        headers.forEach(builder::setHeader); // in place of the default: added to it, a page reader asked for JSON first
        try {
            HttpResponse<InputStream> response = client.send(builder.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            String body;
            try (InputStream in = response.body()) {
                byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
                if (bytes.length > MAX_BODY_BYTES) {
                    throw new SourceFetchException("GET " + uri.getHost() + " sent more than " + MAX_BODY_BYTES + " bytes");
                }
                body = new String(bytes, charset(response));
            }
            return new FetchResponse(response.statusCode(), body, retryAfter(response),
                    response.headers().firstValue("Location").orElse(null));
        } catch (IOException e) {
            throw new SourceFetchException("GET " + uri.getHost() + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceFetchException("GET " + uri.getHost() + " was interrupted", e);
        }
    }

    private static Charset charset(HttpResponse<?> response) {
        return response.headers().firstValue("Content-Type")
                .flatMap(type -> java.util.Arrays.stream(type.split(";"))
                        .map(String::strip)
                        .filter(part -> part.toLowerCase(java.util.Locale.ROOT).startsWith("charset="))
                        .map(part -> part.substring("charset=".length()).replace("\"", ""))
                        .findFirst())
                .flatMap(name -> {
                    try {
                        return java.util.Optional.of(Charset.forName(name));
                    } catch (IllegalArgumentException e) {
                        return java.util.Optional.empty();
                    }
                })
                .orElse(StandardCharsets.UTF_8);
    }

    /** Only the seconds form is read; the HTTP-date form falls back to the default back-off. */
    private static Duration retryAfter(HttpResponse<?> response) {
        return response.headers()
                .firstValue("Retry-After")
                .map(String::strip)
                .filter(value -> value.matches("\\d{1,9}"))
                .map(value -> Duration.ofSeconds(Long.parseLong(value)))
                .orElse(null);
    }
}
