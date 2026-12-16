package com.jobradar.identity.application.port;

import com.jobradar.identity.domain.AppUser;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence port for accounts; implemented by Spring Data JPA in {@code infra.persistence}. */
public interface UserRepository {

    AppUser save(AppUser user);

    Optional<AppUser> findById(UUID id);

    /** Looks up by the normalized (lower-case) address, including deleted (scrubbed) rows. */
    Optional<AppUser> findByEmail(String email);

    boolean existsByEmail(String email);

    long count();

    /** Accounts deleted at or after {@code since}, oldest first. */
    List<AppUser> findDeletedSince(Instant since);
}
