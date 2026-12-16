package com.jobradar.ingestion.infra.gmail;

/** The mailbox cannot be read: the refresh token was revoked or expired, or Gmail refused the request. */
class GmailAccessException extends RuntimeException {

    GmailAccessException(String message) {
        super(message);
    }
}
