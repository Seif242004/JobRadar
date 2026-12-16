package com.jobradar.agent.domain;

import tools.jackson.databind.JsonNode;

/**
 * What the UI renders for a tool message ({@code message.tool_result}): success, a one-line summary and
 * the card payload.
 */
public record StoredToolResult(boolean ok, String summary, JsonNode result) {}
