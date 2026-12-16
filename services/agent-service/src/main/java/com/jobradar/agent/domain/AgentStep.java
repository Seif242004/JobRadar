package com.jobradar.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

/**
 * One model call or tool call of a run, written as soon as it finishes so that a run can be replayed
 * and debugged even when it later fails. Input and output are truncated by the caller.
 */
@Entity
@Table(name = "agent_step")
public class AgentStep {

    @Id
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(nullable = false)
    private int idx;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StepKind kind;

    @Column(nullable = false)
    private String name;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private JsonNode input;

    @JdbcTypeCode(SqlTypes.JSON)
    private JsonNode output;

    @Column(name = "latency_ms", nullable = false)
    private int latencyMs;

    private String error;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AgentStep() {}

    public static AgentStep of(UUID id, UUID runId, int idx, StepKind kind, String name, JsonNode input,
            JsonNode output, long latencyMs, String error, Instant now) {
        AgentStep step = new AgentStep();
        step.id = Objects.requireNonNull(id, "id");
        step.runId = Objects.requireNonNull(runId, "runId");
        step.idx = idx;
        step.kind = Objects.requireNonNull(kind, "kind");
        step.name = Objects.requireNonNull(name, "name");
        step.input = Objects.requireNonNull(input, "input");
        step.output = output;
        step.latencyMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0, latencyMs));
        step.error = error == null ? null : Texts.truncate(error, 1000);
        step.createdAt = now;
        return step;
    }

    public UUID id() {
        return id;
    }

    public UUID runId() {
        return runId;
    }

    public int idx() {
        return idx;
    }

    public StepKind kind() {
        return kind;
    }

    public String name() {
        return name;
    }

    public JsonNode input() {
        return input;
    }

    public JsonNode output() {
        return output;
    }

    public int latencyMs() {
        return latencyMs;
    }

    public String error() {
        return error;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
