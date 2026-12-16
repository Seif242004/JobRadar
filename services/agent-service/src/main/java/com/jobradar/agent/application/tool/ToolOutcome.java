package com.jobradar.agent.application.tool;

import com.jobradar.agent.domain.chat.ToolCall;

/**
 * One executed (or rejected) tool call.
 *
 * @param error what went wrong, for the step trace; null when the tool succeeded
 */
public record ToolOutcome(ToolCall call, ToolResult result, long latencyMs, String error) {}
