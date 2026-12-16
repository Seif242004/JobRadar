package com.jobradar.matching.application.port;

/**
 * A downstream service could not answer. Callers degrade (score without that signal) and record
 * {@link #tag()} in the match's explanation, so a user can see why a score is what it is.
 *
 * @see #BUDGET_EXHAUSTED
 */
public class DownstreamException extends RuntimeException {

    /** llm-gateway refused because the user's or the system's LLM budget is spent (HTTP 429). */
    public static final String BUDGET_EXHAUSTED = "budget-exhausted";
    /** The service is down, timed out, or has no provider available (HTTP 503 or I/O error). */
    public static final String UNAVAILABLE = "unavailable";
    /** The service answered with something unusable. */
    public static final String ERROR = "error";

    private final String downstream;
    private final String reason;

    public DownstreamException(String downstream, String reason, String message, Throwable cause) {
        super(downstream + " " + reason + ": " + message, cause);
        this.downstream = downstream;
        this.reason = reason;
    }

    public DownstreamException(String downstream, String reason, String message) {
        this(downstream, reason, message, null);
    }

    public String downstream() {
        return downstream;
    }

    public String reason() {
        return reason;
    }

    /** For example {@code llm-gateway:budget-exhausted}. */
    public String tag() {
        return downstream + ":" + reason;
    }
}
