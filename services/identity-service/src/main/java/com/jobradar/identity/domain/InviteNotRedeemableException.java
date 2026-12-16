package com.jobradar.identity.domain;

/** An invite code cannot be used to register; {@link #reason()} says why. */
public class InviteNotRedeemableException extends RuntimeException {

    public enum Reason {
        UNKNOWN,
        ALREADY_USED,
        EXPIRED,
        EMAIL_MISMATCH
    }

    private final Reason reason;

    public InviteNotRedeemableException(Reason reason) {
        super(switch (reason) {
            case UNKNOWN -> "the invite code does not exist";
            case ALREADY_USED -> "the invite code has already been used";
            case EXPIRED -> "the invite code has expired";
            case EMAIL_MISMATCH -> "the invite code was issued for a different email address";
        });
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
