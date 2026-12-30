package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.Attempt;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A provider call failed. The {@link Kind} decides what the router does next: a {@code BAD_REQUEST} is the
 * caller's fault and would fail the same way everywhere, so the router stops; everything else is a problem
 * with this provider (overloaded, down, misconfigured, model retired) and the next candidate may succeed.
 *
 * <p>Messages never contain request bodies: provider error bodies can echo the prompt.
 */
public class ProviderException extends RuntimeException {

    public enum Kind { RATE_LIMITED, SERVER_ERROR, TIMEOUT, CONNECTION, BAD_REQUEST, AUTH, NOT_FOUND, PROTOCOL }

    private static final List<String> KNOWN_WORDS = List.of("degraded", "input_type", "dimensions",
            "encoding_format", "truncate", "token", "long", "maximum", "batch", "schema", "model", "account");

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
            // NVIDIA answers 400 "DEGRADED function cannot be invoked" while a hosted model is down.
            case 400 -> detail != null && detail.contains("DEGRADED") ? Kind.SERVER_ERROR : Kind.BAD_REQUEST;
            case 413, 422 -> Kind.BAD_REQUEST;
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

    /**
     * Which known words the provider's message holds, for the log. The message itself stays out of it: it can
     * repeat what was sent.
     */
    public String about() {
        String message = String.valueOf(getMessage()).toLowerCase(Locale.ROOT);
        String found = KNOWN_WORDS.stream().filter(message::contains).collect(Collectors.joining(","));
        return found.isEmpty() ? "-" : found;
    }

    /** A short machine-readable reason for the attempt list, such as {@code http_503} or {@code timeout}. */
    public String reason() {
        return status > 0 ? "http_" + status : kind.name().toLowerCase(Locale.ROOT);
    }
}
