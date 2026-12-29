package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.Attempt;

/**
 * A provider call failed. The {@link Kind} decides what the router does next: a {@code BAD_REQUEST} is the
 * caller's fault and would fail the same way everywhere, so the router stops; everything else is a problem
 * with this provider (overloaded, down, misconfigured, model retired) and the next candidate may succeed.
 *
 * <p>Messages never contain request bodies: provider error bodies can echo the prompt.
 */
public class ProviderException extends RuntimeException {

    public enum Kind { RATE_LIMITED, SERVER_ERROR, TIMEOUT, CONNECTION, BAD_REQUEST, AUTH, NOT_FOUND, PROTOCOL }

    private final String provider;
    private final Kind kind;
    private final int status;

    public ProviderException(String provider, Kind kind, int status, String message) {
        super(message);
        this.provider = provider;
        this.kind = kind;
        this.status = status;
    }

    public ProviderException(String provider, Kind kind, int status, String message, Throwable cause) {
        super(message, cause);
        this.provider = provider;
        this.kind = kind;
        this.status = status;
    }

    /** Maps an HTTP error status to a kind. 422 counts as a bad request because the body was understood but invalid. */
    public static ProviderException fromStatus(String provider, int status, String detail) {
        Kind kind = switch (status) {
            case 400, 413, 422 -> Kind.BAD_REQUEST;
            case 401, 403 -> Kind.AUTH;
            // 410 is how NVIDIA answers for a model it has retired.
            case 404, 410 -> Kind.NOT_FOUND;
            case 408 -> Kind.TIMEOUT;
            case 429 -> Kind.RATE_LIMITED;
            default -> status >= 500 ? Kind.SERVER_ERROR : Kind.PROTOCOL;
        };
        String message = provider + " answered HTTP " + status + (detail == null || detail.isBlank() ? "" : ": " + detail);
        return new ProviderException(provider, kind, status, message);
    }

    public static ProviderException protocol(String provider, String message) {
        return new ProviderException(provider, Kind.PROTOCOL, 0, provider + ": " + message);
    }

    public String provider() {
        return provider;
    }

    public Kind kind() {
        return kind;
    }

    /** The HTTP status, or 0 when the failure happened below HTTP (timeout, refused connection). */
    public int status() {
        return status;
    }

    public boolean retryable() {
        return kind != Kind.BAD_REQUEST;
    }

    public Attempt.Outcome outcome() {
        return switch (kind) {
            case RATE_LIMITED -> Attempt.Outcome.RATE_LIMITED;
            case TIMEOUT -> Attempt.Outcome.TIMEOUT;
            case BAD_REQUEST -> Attempt.Outcome.REJECTED;
            default -> Attempt.Outcome.ERROR;
        };
    }

    /** A short machine-readable reason for the attempt list, such as {@code http_503} or {@code timeout}. */
    public String reason() {
        return status > 0 ? "http_" + status : kind.name().toLowerCase(java.util.Locale.ROOT);
    }
}
