package com.jobradar.application.application.port;

/** A send that did not succeed. {@link Kind} decides whether a retry is safe. */
public class MailDeliveryException extends RuntimeException {

    public enum Kind {
        /** The user's grant is missing, expired or revoked: only the user can fix it. Nothing was sent. */
        NOT_LINKED,
        /** The provider refused the message (4xx, 5xx before acceptance). Nothing was sent; a retry is safe. */
        FAILED,
        /** The request may have reached the provider (a timeout after writing it). A retry could double-send. */
        UNCERTAIN
    }

    private final Kind kind;

    public MailDeliveryException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public MailDeliveryException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
