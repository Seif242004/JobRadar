package com.jobradar.starter.web;

import java.net.URI;
import org.springframework.http.HttpStatus;

/**
 * A failure the client can act on, rendered as an RFC 9457 problem with a stable {@code type} URI.
 * Throw a subclass (or this class with a slug) from any layer; the shared advice renders it.
 */
public class ApiException extends RuntimeException {

    public static final String TYPE_BASE = "https://jobradar.dev/problems/";

    private final HttpStatus status;
    private final String slug;
    private final String title;

    public ApiException(HttpStatus status, String slug, String title, String detail) {
        super(detail);
        this.status = status;
        this.slug = slug;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public URI type() {
        return URI.create(TYPE_BASE + slug);
    }

    public String title() {
        return title;
    }

    public static ApiException notFound(String what, Object id) {
        return new ApiException(HttpStatus.NOT_FOUND, "not-found", what + " not found",
                what + " " + id + " does not exist or is not yours");
    }

    public static ApiException conflict(String slug, String title, String detail) {
        return new ApiException(HttpStatus.CONFLICT, slug, title, detail);
    }

    public static ApiException badRequest(String slug, String title, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, slug, title, detail);
    }

    public static ApiException forbidden(String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, "forbidden", "Forbidden", detail);
    }

    public static ApiException unavailable(String slug, String title, String detail) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, slug, title, detail);
    }
}
