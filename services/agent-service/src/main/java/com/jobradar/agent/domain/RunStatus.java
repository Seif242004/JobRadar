package com.jobradar.agent.domain;

/** How an agent run ended. */
public enum RunStatus {
    RUNNING,
    /** The model gave a final answer. */
    COMPLETED,
    /** The step limit was reached; the last step answered with what was known. */
    MAX_STEPS,
    /** The run's token budget was spent before the model could answer. */
    BUDGET_EXCEEDED,
    /** The client went away (or pressed stop) and the run was cancelled. */
    CANCELLED,
    /** The model or the gateway failed. */
    FAILED;

    public boolean finished() {
        return this != RUNNING;
    }
}
