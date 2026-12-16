package com.jobradar.application.application.port;

import com.jobradar.application.domain.OutgoingEmail;
import java.util.UUID;

/**
 * Sends one application email. Three adapters, chosen by {@code jobradar.applications.sender}: the
 * user's own Gmail (production), SMTP (Mailpit in docker compose, for end-to-end tests) and a log/file
 * writer for local demos. Nothing in this interface can send without an application id in a claimed
 * send ledger row behind it; that is the caller's contract.
 */
public interface MailSender {

    enum Readiness {
        READY,
        /** Gmail mode, and this user has not linked an account. */
        NOT_LINKED,
        /** The adapter is missing configuration (Google client, encryption key, SMTP host). */
        NOT_CONFIGURED
    }

    /** {@code gmail}, {@code smtp} or {@code log}; recorded on the send ledger. */
    String name();

    Readiness readiness(UUID userId);

    /**
     * @return the provider's id of the sent message
     * @throws MailDeliveryException when the email did not go out, or may not have
     */
    String send(UUID userId, OutgoingEmail email);
}
