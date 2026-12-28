package com.jobradar.tailoring.application.port;

/**
 * Another service failed or was unreachable. Transient by nature: a Kafka consumer retries, an
 * on-demand request answers 503.
 */
public class DownstreamException extends RuntimeException {

    public static final String UNAVAILABLE = "unavailable";
    public static final String BUDGET_EXHAUSTED = "budget-exhausted";
    public static final String ERROR = "error";
    /** The LLM gateway has no provider with a key. */
    public static final String NOT_SET_UP = "not-set-up";

    private final String service;
    private final String reason;

    public DownstreamException(String service, String reason, String message) {
        this(service, reason, message, null);
    }

    public DownstreamException(String service, String reason, String message, Throwable cause) {
        super(service + " " + reason + ": " + message, cause);
        this.service = service;
        this.reason = reason;
    }

    public String service() {
        return service;
    }

    public String reason() {
        return reason;
    }
}
