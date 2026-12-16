package com.jobradar.agent.domain.chat;

import java.util.Locale;

/** Roles of the provider-neutral chat protocol llm-gateway speaks (serialised in lower case). */
public enum ChatRole {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL;

    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }
}
