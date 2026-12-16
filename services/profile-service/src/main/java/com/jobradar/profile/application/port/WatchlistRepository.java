package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.WatchlistEntry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WatchlistRepository {

    Optional<WatchlistEntry> findByIdAndUserId(UUID id, UUID userId);

    List<WatchlistEntry> findByUserIdOrderByCompanyNameAsc(UUID userId);

    boolean existsByUserIdAndCompanyNameIgnoreCase(UUID userId, String companyName);

    WatchlistEntry save(WatchlistEntry entry);

    void delete(WatchlistEntry entry);
}
