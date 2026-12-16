package com.jobradar.application.application.port;

import com.jobradar.application.domain.OAuthState;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface OAuthStateRepository {

    OAuthState save(OAuthState state);

    Optional<OAuthState> findById(String state);

    void delete(OAuthState state);

    void deleteByUserId(UUID userId);

    int deleteExpired(Instant now);
}
