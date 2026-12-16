package com.jobradar.llmgateway.infra.provider.mock;

import java.util.Objects;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * A scripted mock answer: when the last user message matches {@code when} (a regex, searched anywhere),
 * answer with {@code reply}, or call tool {@code toolName} with {@code toolArguments} if the request
 * offers that tool.
 */
public record MockRule(Pattern when, String reply, String toolName, JsonNode toolArguments) {

    public MockRule {
        Objects.requireNonNull(when, "when");
        if ((reply == null || reply.isEmpty()) && toolName == null) {
            throw new IllegalArgumentException("mock rule '" + when + "' needs a reply or a tool-call");
        }
    }

    public boolean matches(String text) {
        return when.matcher(text).find();
    }
}
