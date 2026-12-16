package com.jobradar.identity.application.port;

import com.jobradar.identity.domain.SigningKey;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for signing keys. */
public interface SigningKeyRepository {

    SigningKey save(SigningKey key);

    /** The active key, locked so only one instance rotates at a time. */
    Optional<SigningKey> findActiveForUpdate();

    /** The active key plus keys retired at or after {@code retiredSince}, newest first. */
    List<SigningKey> findPublished(Instant retiredSince);

    /** Deletes retired keys (and their encrypted private halves) retired before {@code cutoff}. */
    int deleteRetiredBefore(Instant cutoff);

    /**
     * Writes pending changes now. Needed when retiring the old key before inserting the new one,
     * because Hibernate would otherwise run the insert first and trip the one-active-key index.
     */
    void flush();
}
