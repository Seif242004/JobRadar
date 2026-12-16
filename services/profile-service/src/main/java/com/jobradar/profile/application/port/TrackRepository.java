package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.Track;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrackRepository {

    Optional<Track> findByIdAndUserId(UUID id, UUID userId);

    List<Track> findByUserIdOrderByCreatedAtAsc(UUID userId);

    List<Track> findByUserIdAndBaseCvId(UUID userId, UUID baseCvId);

    boolean existsByUserIdAndNameIgnoreCase(UUID userId, String name);

    long countByUserId(UUID userId);

    Track save(Track track);

    void delete(Track track);
}
