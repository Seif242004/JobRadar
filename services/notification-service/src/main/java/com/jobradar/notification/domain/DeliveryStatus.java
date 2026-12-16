package com.jobradar.notification.domain;

/** Lifecycle of one notification on one channel subscription. */
public enum DeliveryStatus {
    /** Waiting for its first attempt or for a retry ({@code next_attempt_at}). */
    PENDING,
    /** Claimed by a dispatcher; the lease expires if that dispatcher dies mid-send. */
    SENDING,
    SENT,
    /** Gave up: a permanent error or too many attempts. {@code last_error} says why. */
    FAILED,
    /** Not attempted: the channel was disabled or removed before the send. */
    SKIPPED
}
