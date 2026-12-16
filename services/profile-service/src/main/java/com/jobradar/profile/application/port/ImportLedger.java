package com.jobradar.profile.application.port;

import java.time.Instant;
import java.util.UUID;

/** Remembers which import payloads a user already applied, so re-sending the same file is a no-op. */
public interface ImportLedger {

    /** Records the hash; false when this user already imported exactly this content. */
    boolean recordIfNew(UUID userId, String kind, String contentHash, Instant now);
}
