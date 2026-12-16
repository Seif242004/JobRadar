package com.jobradar.application.domain;

/** SCHEDULED until its time, then DUE until the user acts on it; CANCELLED when an answer made it moot. */
public enum FollowUpStatus {
    SCHEDULED,
    DUE,
    DONE,
    CANCELLED
}
