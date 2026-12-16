package com.jobradar.agent.application.view;

import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.AgentStep;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** One agent run with its step trace, for debugging an answer ("why did it say that?"). */
public record RunView(UUID id, UUID conversationId, String promptVersion, String provider, String model,
        String status, int steps, int inputTokens, int outputTokens, BigDecimal costUsd, String error,
        Instant startedAt, Instant finishedAt, List<StepView> trace) {

    public record StepView(int idx, String kind, String name, JsonNode input, JsonNode output, int latencyMs,
            String error, Instant createdAt) {

        static StepView of(AgentStep s) {
            return new StepView(s.idx(), s.kind().name(), s.name(), s.input(), s.output(), s.latencyMs(), s.error(),
                    s.createdAt());
        }
    }

    public static RunView of(AgentRun run, List<AgentStep> steps) {
        return new RunView(run.id(), run.conversationId(), run.promptVersion(), run.provider(), run.model(),
                run.status().name(), run.steps(), run.inputTokens(), run.outputTokens(), run.costUsd(), run.error(),
                run.startedAt(), run.finishedAt(), steps.stream().map(StepView::of).toList());
    }
}
