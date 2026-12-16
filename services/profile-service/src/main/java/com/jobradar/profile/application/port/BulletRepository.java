package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bullets are always looked up together with their owner, so one user can never reach another's. */
public interface BulletRepository {

    Optional<Bullet> findByIdAndUserId(UUID id, UUID userId);

    List<Bullet> findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(UUID userId);

    List<Bullet> findByUserIdAndStatusOrderBySectionAscPositionAscCreatedAtAsc(UUID userId, BulletStatus status);

    List<Bullet> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);

    long countByUserIdAndStatus(UUID userId, BulletStatus status);

    boolean existsByUserIdAndSectionAndText(UUID userId, BulletSection section, String text);

    /** The next free position at the end of a section. */
    int nextPosition(UUID userId, BulletSection section);

    Bullet save(Bullet bullet);

    void delete(Bullet bullet);
}
