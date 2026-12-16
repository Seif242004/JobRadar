package com.jobradar.notification.domain;

/** What was already done for a (user, posting) pair; at most one push per posting. */
public enum AlertOutcome {
    APPLY_NOW,
    HOT_PUSH,
    /** Queued for the warm batch; a later apply-now or hot push may still supersede it. */
    WARM_BATCH;

    public boolean pushed() {
        return this == APPLY_NOW || this == HOT_PUSH;
    }
}
