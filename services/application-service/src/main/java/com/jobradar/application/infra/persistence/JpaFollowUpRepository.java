package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.domain.FollowUp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface JpaFollowUpRepository extends Repository<FollowUp, UUID>, FollowUpRepository {

    @Override
    @Modifying
    @Transactional
    @Query("""
            update FollowUp f set f.status = com.jobradar.application.domain.FollowUpStatus.DUE, f.updatedAt = :now
            where f.status = com.jobradar.application.domain.FollowUpStatus.SCHEDULED and f.dueAt <= :now
            """)
    int markDue(Instant now);

    @Override
    @Modifying
    @Transactional
    @Query("""
            update FollowUp f set f.status = com.jobradar.application.domain.FollowUpStatus.CANCELLED, f.updatedAt = :now
            where f.applicationId = :applicationId
              and f.status in (com.jobradar.application.domain.FollowUpStatus.SCHEDULED,
                               com.jobradar.application.domain.FollowUpStatus.DUE)
            """)
    int cancelOpen(UUID applicationId, Instant now);

    @Override
    @Modifying
    @Transactional
    @Query("delete from FollowUp f where f.userId = :userId")
    void deleteByUserId(UUID userId);
}
