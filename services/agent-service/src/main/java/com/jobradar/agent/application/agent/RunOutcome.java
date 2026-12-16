package com.jobradar.agent.application.agent;

import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.RunTotals;
import java.util.UUID;

/**
 * How a run ended.
 *
 * @param answer      the final answer text the user saw
 * @param messageId   the stored final assistant message; null when the run failed before answering
 * @param error       what went wrong, for a FAILED run
 * @param problemType the gateway's problem slug for a FAILED run ({@code budget-exhausted}, …), or null
 */
public record RunOutcome(RunStatus status, String answer, UUID messageId, RunTotals totals, String error,
        String problemType) {

    static RunOutcome answered(RunStatus status, String answer, UUID messageId, RunTotals totals) {
        return new RunOutcome(status, answer, messageId, totals, null, null);
    }

    static RunOutcome cancelled(RunTotals totals) {
        return new RunOutcome(RunStatus.CANCELLED, null, null, totals, null, null);
    }

    public static RunOutcome failed(RunTotals totals, String error, String problemType) {
        return new RunOutcome(RunStatus.FAILED, null, null, totals, error, problemType);
    }
}
