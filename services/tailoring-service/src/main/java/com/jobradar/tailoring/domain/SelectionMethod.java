package com.jobradar.tailoring.domain;

/** Who chose the bullets: the LLM (validated), or the deterministic fallback selector. */
public enum SelectionMethod {
    LLM,
    FALLBACK
}
