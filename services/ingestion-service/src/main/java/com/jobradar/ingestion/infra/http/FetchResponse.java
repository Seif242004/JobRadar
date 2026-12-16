package com.jobradar.ingestion.infra.http;

import java.time.Duration;

/**
 * An HTTP answer.
 *
 * @param status     HTTP status code
 * @param body       response body as text; never null
 * @param retryAfter the {@code Retry-After} header in its seconds form, or null when absent
 * @param location   the {@code Location} header of a redirect, or null
 */
public record FetchResponse(int status, String body, Duration retryAfter, String location) {

    public FetchResponse {
        body = body == null ? "" : body;
    }

    public FetchResponse(int status, String body, Duration retryAfter) {
        this(status, body, retryAfter, null);
    }

    public boolean isRedirect() {
        return status >= 300 && status < 400 && location != null;
    }

    public static FetchResponse ok(String body) {
        return new FetchResponse(200, body, null);
    }

    public static FetchResponse status(int status) {
        return new FetchResponse(status, "", null);
    }

    public boolean isSuccess() {
        return status >= 200 && status < 300;
    }
}
