package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface JpaBulletRepository extends Repository<Bullet, UUID>, BulletRepository {

    @Override
    @Query("select coalesce(max(b.position) + 1, 0) from Bullet b where b.userId = :userId and b.section = :section")
    int nextPosition(UUID userId, BulletSection section);
}
