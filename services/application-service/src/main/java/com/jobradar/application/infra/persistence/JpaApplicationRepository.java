package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.domain.Application;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface JpaApplicationRepository extends Repository<Application, UUID>, ApplicationRepository {

    @Override
    default List<Application> page(UUID userId, ApplicationStatus status, UUID beforeId, int limit) {
        // UUIDv7 ids grow with creation time, so "id < cursor, order by id desc" is a stable keyset page.
        // Four derived queries rather than one with "(:x is null or ...)", which PostgreSQL cannot type.
        Limit max = Limit.of(limit);
        if (status == null) {
            return beforeId == null ? findByUserIdOrderByIdDesc(userId, max)
                    : findByUserIdAndIdLessThanOrderByIdDesc(userId, beforeId, max);
        }
        return beforeId == null ? findByUserIdAndStatusOrderByIdDesc(userId, status, max)
                : findByUserIdAndStatusAndIdLessThanOrderByIdDesc(userId, status, beforeId, max);
    }

    List<Application> findByUserIdOrderByIdDesc(UUID userId, Limit limit);

    List<Application> findByUserIdAndIdLessThanOrderByIdDesc(UUID userId, UUID beforeId, Limit limit);

    List<Application> findByUserIdAndStatusOrderByIdDesc(UUID userId, ApplicationStatus status, Limit limit);

    List<Application> findByUserIdAndStatusAndIdLessThanOrderByIdDesc(UUID userId, ApplicationStatus status,
            UUID beforeId, Limit limit);

    @Override
    @Query("""
            select count(a) from Application a
            where a.userId = :userId and a.channel = com.jobradar.contracts.events.ApplyChannel.EMAIL
              and a.approvedAt >= :since
            """)
    long countEmailApprovalsSince(UUID userId, Instant since);

    @Override
    @Query(value = """
            select a.* from application a join application_send s on s.application_id = a.id
            where a.status = 'APPROVED' and s.state = 'SENT'
            order by a.id
            limit :limit
            """, nativeQuery = true)
    List<Application> findApprovedWithSentLedger(int limit);

    @Override
    @Query(value = """
            select * from application
            where status = 'INTERVIEW' and interview_at > :from and interview_at <= :to
              and interview_reminded_for is distinct from interview_at
            order by interview_at
            limit :limit
            """, nativeQuery = true)
    List<Application> findInterviewsToRemind(Instant from, Instant to, int limit);

    @Override
    @Modifying
    @Transactional
    @Query("delete from Application a where a.userId = :userId")
    void deleteByUserId(UUID userId);
}
