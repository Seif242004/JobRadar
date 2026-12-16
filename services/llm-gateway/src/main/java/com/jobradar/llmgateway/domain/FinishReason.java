package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Why the model stopped generating. */
public enum FinishReason {
    STOP, TOOL_CALLS, LENGTH, CONTENT_FILTER;

    @JsonValue
    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }
}
