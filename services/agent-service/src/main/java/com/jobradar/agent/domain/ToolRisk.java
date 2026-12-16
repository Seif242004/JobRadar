package com.jobradar.agent.domain;

/**
 * What a tool may do to the user's data. There is deliberately no level for acting in the user's name
 * (sending, approving, confirming): such tools do not exist.
 */
public enum ToolRisk {
    /** Reads only. */
    READ,
    /** Changes something the user can undo (a tailored CV version, ranking feedback). */
    REVERSIBLE,
    /** Creates a proposal or a draft that waits for the user's approval in the web app. */
    PROPOSE
}
