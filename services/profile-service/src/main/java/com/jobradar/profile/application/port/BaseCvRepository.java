package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.BaseCv;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BaseCvRepository {

    Optional<BaseCv> findByIdAndUserId(UUID id, UUID userId);

    List<BaseCv> findByUserIdOrderByCreatedAtAsc(UUID userId);

    boolean existsByUserIdAndNameIgnoreCase(UUID userId, String name);

    long countByUserId(UUID userId);

    BaseCv save(BaseCv baseCv);

    void delete(BaseCv baseCv);
}
