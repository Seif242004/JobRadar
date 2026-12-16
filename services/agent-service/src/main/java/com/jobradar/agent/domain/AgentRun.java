package com.jobradar.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One turn of the agent loop: which prompt version ran, on which model, how many steps, the tokens and
 * cost the gateway reported, and how it ended.
 */
@Entity
@Table(name = "agent_run")
public class AgentRun {

    /** A run left RUNNING longer than this (the process died) no longer blocks its conversation. */
    public static final Duration STALE_AFTER = Duration.ofMinutes(10);

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "prompt_version", nullable = false)
    private String promptVersion;

    private String model;
    private String provider;

    @Column(nullable = false)
    private int steps;

    @Column(name = "input_tokens", nullable = false)
    private int inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private int outputTokens;

    @Column(name = "cost_usd", nullable = false)
    private BigDecimal costUsd = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RunStatus status;

    private String error;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected AgentRun() {}

    public static AgentRun start(UUID id, UUID conversationId, UUID userId, String promptVersion, Instant now) {
        AgentRun run = new AgentRun();
        run.id = Objects.requireNonNull(id, "id");
        run.conversationId = Objects.requireNonNull(conversationId, "conversationId");
        run.userId = Objects.requireNonNull(userId, "userId");
        run.promptVersion = Objects.requireNonNull(promptVersion, "promptVersion");
        run.status = RunStatus.RUNNING;
        run.startedAt = now;
        return run;
    }

    /** Ends the run with the totals the loop measured. A finished run is never reopened. */
    public void finish(RunTotals totals, RunStatus outcome, String errorMessage, Instant now) {
        if (status.finished()) {
            throw new IllegalStateException("run " + id + " already finished as " + status);
        }
        if (outcome == RunStatus.RUNNING) {
            throw new IllegalArgumentException("a run cannot finish as RUNNING");
        }
        steps = totals.steps();
        inputTokens = totals.inputTokens();
        outputTokens = totals.outputTokens();
        costUsd = totals.costUsd();
        provider = totals.provider();
        model = totals.model();
        status = outcome;
        error = errorMessage == null ? null : Texts.truncate(errorMessage, 1000);
        finishedAt = now;
    }

    public boolean activeAt(Instant now) {
        return status == RunStatus.RUNNING && startedAt.plus(STALE_AFTER).isAfter(now);
    }

    public UUID id() {
        return id;
    }

    public UUID conversationId() {
        return conversationId;
    }

    public UUID userId() {
        return userId;
    }

    public String promptVersion() {
        return promptVersion;
    }

    public String model() {
        return model;
    }

    public String provider() {
        return provider;
    }

    public int steps() {
        return steps;
    }

    public int inputTokens() {
        return inputTokens;
    }

    public int outputTokens() {
        return outputTokens;
    }

    public BigDecimal costUsd() {
        return costUsd;
    }

    public RunStatus status() {
        return status;
    }

    public String error() {
        return error;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public Instant finishedAt() {
        return finishedAt;
    }
}
