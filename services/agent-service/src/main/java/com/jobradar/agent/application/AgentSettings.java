package com.jobradar.agent.application;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tunables of the copilot, under {@code jobradar.agent}. Token figures are approximate (characters / 4)
 * except where the gateway reports real usage.
 *
 * @param profile               task profile the loop asks llm-gateway for ({@code smart}, {@code fast}, …)
 * @param taskProfile           profile for the narrow JSON task prompts behind some tools
 * @param maxSteps              model calls per run; the last one must answer without tools
 * @param runTokenBudget        input plus output tokens one run may spend, as the gateway reports them
 * @param historyTokenBudget    how much of the earlier conversation is replayed to the model
 * @param toolResultTokenBudget how much of one tool result the model sees
 * @param stepPayloadMaxChars   cap on the input and output stored on each {@code agent_step} row
 * @param toolTimeout           wall-clock limit for the tool calls of one step
 * @param messagesPerHour       user messages one user may send per hour, across conversations
 * @param streamTimeout         how long an SSE response may stay open
 */
@ConfigurationProperties("jobradar.agent")
public record AgentSettings(String profile, String taskProfile, int maxSteps, double temperature,
        int maxOutputTokens, int runTokenBudget, int historyTokenBudget, int toolResultTokenBudget,
        int stepPayloadMaxChars, Duration toolTimeout, ZoneId timezone, int messagesPerHour,
        Duration streamTimeout) {

    public AgentSettings {
        profile = blank(profile) ? "smart" : profile;
        taskProfile = blank(taskProfile) ? profile : taskProfile;
        maxSteps = maxSteps <= 0 ? 8 : maxSteps;
        temperature = temperature < 0 ? 0.2 : temperature;
        maxOutputTokens = maxOutputTokens <= 0 ? 1024 : maxOutputTokens;
        runTokenBudget = runTokenBudget <= 0 ? 60_000 : runTokenBudget;
        historyTokenBudget = historyTokenBudget <= 0 ? 6_000 : historyTokenBudget;
        toolResultTokenBudget = toolResultTokenBudget <= 0 ? 1_500 : toolResultTokenBudget;
        stepPayloadMaxChars = stepPayloadMaxChars <= 0 ? 4_000 : stepPayloadMaxChars;
        toolTimeout = toolTimeout == null ? Duration.ofSeconds(20) : toolTimeout;
        timezone = timezone == null ? ZoneId.of("Africa/Cairo") : timezone;
        messagesPerHour = messagesPerHour <= 0 ? 30 : messagesPerHour;
        streamTimeout = streamTimeout == null ? Duration.ofSeconds(170) : streamTimeout;
    }

    /** Every default, as {@code application.yml} sets them; handy in tests. */
    public static AgentSettings defaults() {
        return new AgentSettings(null, null, 0, 0.2, 0, 0, 0, 0, 0, null, null, 0, null);
    }

    public AgentSettings withMaxSteps(int steps) {
        return new AgentSettings(profile, taskProfile, steps, temperature, maxOutputTokens, runTokenBudget,
                historyTokenBudget, toolResultTokenBudget, stepPayloadMaxChars, toolTimeout, timezone,
                messagesPerHour, streamTimeout);
    }

    public AgentSettings withRunTokenBudget(int tokens) {
        return new AgentSettings(profile, taskProfile, maxSteps, temperature, maxOutputTokens, tokens,
                historyTokenBudget, toolResultTokenBudget, stepPayloadMaxChars, toolTimeout, timezone,
                messagesPerHour, streamTimeout);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
