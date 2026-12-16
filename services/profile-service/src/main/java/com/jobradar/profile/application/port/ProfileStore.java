package com.jobradar.profile.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Creates and erases whole profiles. Implemented with plain SQL because creation must be safe under
 * concurrency (the {@code user.registered} event and the user's first request can race, and
 * {@code insert ... on conflict do nothing} settles that in the database) and erasure is one
 * cascading delete.
 */
public interface ProfileStore {

    /**
     * Makes sure the profile, its default preferences and an empty header exist.
     *
     * @return true if this call created the profile
     */
    boolean provision(UUID userId, Instant now);

    /** Deletes every row of this user; returns whether a profile existed. */
    boolean erase(UUID userId);
}
