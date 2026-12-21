package com.jobradar.identity.application.port;

import com.jobradar.identity.domain.Invite;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for invites. */
public interface InviteRepository {

    Invite save(Invite invite);

    /** Locks the row, so two sign-ups racing for one code cannot both succeed. */
    Optional<Invite> findByCodeForUpdate(String code);

    boolean existsByCode(String code);

    void delete(Invite invite);

    /** Newest first; with a cursor, only invites strictly after ({@code createdAt}, {@code code}) in that order. */
    List<Invite> findPage(Instant cursorCreatedAt, String cursorCode, int limit);
}
