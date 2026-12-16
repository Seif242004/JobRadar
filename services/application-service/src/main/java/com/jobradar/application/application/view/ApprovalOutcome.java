package com.jobradar.application.application.view;

/** What happened to one application in an approval request. */
public enum ApprovalOutcome {
    /** Approved; nothing to send (apply-assist channels): the UI opens {@code applyUrl}. */
    APPROVED,
    /** Approved and the email left from the user's account. */
    SENT,
    /** Already approved or further along; nothing changed and nothing was sent again. */
    UNCHANGED,
    /** Approved, but the email did not go out; approving again retries. */
    SEND_FAILED,
    /** Approved, and the provider may or may not have the email; the user must check before anything else. */
    SEND_UNCERTAIN,
    /** Today's cap is used up; this one is still PROPOSED. */
    CAP_REACHED,
    NOT_FOUND,
    /** The status does not allow approval (withdrawn, for example). */
    NOT_APPROVABLE,
    /** Gmail not linked, or no CV attached: approval would not be able to send. */
    BLOCKED
}
