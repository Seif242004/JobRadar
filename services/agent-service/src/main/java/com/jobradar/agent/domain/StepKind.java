package com.jobradar.agent.domain;

/** An agent step is either a model call or a tool call. */
public enum StepKind {
    LLM,
    TOOL
}
