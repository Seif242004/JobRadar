package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** What a model (and the adapter serving it) can do. Routing skips candidates that lack what a request needs. */
public enum Capability {
    CHAT, TOOLS, JSON, VISION, EMBEDDING, STREAMING;

    @JsonValue
    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }
}
