package com.jobradar.identity.application.port;

import com.jobradar.identity.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistence port for refresh tokens. */
public interface RefreshTokenRepository {

    RefreshToken save(RefreshToken token);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Locks the row: two concurrent refreshes with the same token are serialized, so the second one
     * sees the token as rotated (reuse) instead of both minting a successor.
     */
    Optional<RefreshToken> findByTokenHashForUpdate(String tokenHash);

    /** Revokes every still-valid token of a login session; returns how many were revoked. */
    int revokeFamily(UUID familyId, Instant now);

    /** Revokes every still-valid token of a user (account deletion). */
    int revokeAllForUser(UUID userId, Instant now);

    /** Deletes tokens that expired before {@code cutoff}; they can no longer be used or replayed. */
    int deleteExpiredBefore(Instant cutoff);
}
