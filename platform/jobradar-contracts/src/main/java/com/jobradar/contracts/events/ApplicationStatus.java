package com.jobradar.contracts.events;

/** Lifecycle of an application; transitions are enforced by application-service. */
public enum ApplicationStatus {
    PROPOSED,
    APPROVED,
    SENT,
    APPLIED_MANUALLY,
    REPLIED,
    INTERVIEW,
    OFFER,
    REJECTED,
    GHOSTED,
    WITHDRAWN
}
