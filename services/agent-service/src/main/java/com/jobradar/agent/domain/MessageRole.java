package com.jobradar.agent.domain;

/** Who wrote a stored message. The system prompt is rebuilt for every run and never stored. */
public enum MessageRole {
    USER,
    ASSISTANT,
    TOOL
}
