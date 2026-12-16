package com.jobradar.application.domain;

/** Where a proposal came from: the user, the agent (on the user's token), or the cv.tailored pipeline. */
public enum ProposedBy {
    USER,
    AGENT,
    SYSTEM
}
