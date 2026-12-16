package com.jobradar.application.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The double-send guard ({@code application_send}). {@link #claim} is one atomic statement: two
 * concurrent approvals (two tabs, a retry, a replayed request) can never both get {@link Claim#CLAIMED}.
 */
public interface SendLedger {

    enum State { IN_FLIGHT, SENT, FAILED, UNCERTAIN }

    enum Claim {
        /** This caller may send now. */
        CLAIMED,
        /** Another request is sending right now. */
        IN_FLIGHT,
        /** The email already went out. */
        ALREADY_SENT,
        /** A previous attempt may or may not have reached the provider; only the user can resolve it. */
        UNCERTAIN
    }

    /** Claims the send: inserts IN_FLIGHT, or moves FAILED back to IN_FLIGHT for a retry. */
    Claim claim(UUID applicationId, UUID userId, String sender, Instant now);

    void markSent(UUID applicationId, String messageId, Instant now);

    void markFailed(UUID applicationId, String error, Instant now);

    void markUncertain(UUID applicationId, String error, Instant now);

    /** The user checked their Sent folder and says it went out. */
    void confirmSent(UUID applicationId, Instant now);

    Optional<State> state(UUID applicationId);

    /** IN_FLIGHT rows older than {@code before} (a crash mid-send) become UNCERTAIN. */
    int expireInFlight(Instant before, Instant now);

    void deleteByUserId(UUID userId);
}
