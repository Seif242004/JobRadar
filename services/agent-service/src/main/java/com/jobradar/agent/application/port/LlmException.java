package com.jobradar.agent.application.port;

/**
 * llm-gateway refused or failed a call. Carries the gateway's problem type (for example
 * {@code budget-exhausted}, {@code no-provider-available}) so callers can degrade or explain.
 */
public class LlmException extends RuntimeException {

    private final int status;
    private final String problemType;

    public LlmException(int status, String problemType, String detail) {
        super(detail);
        this.status = status;
        this.problemType = problemType;
    }

    public LlmException(int status, String problemType, String detail, Throwable cause) {
        super(detail, cause);
        this.status = status;
        this.problemType = problemType;
    }

    public int status() {
        return status;
    }

    /** The slug of the problem type, such as {@code budget-exhausted}; {@code gateway-error} when unknown. */
    public String problemType() {
        return problemType;
    }
}
