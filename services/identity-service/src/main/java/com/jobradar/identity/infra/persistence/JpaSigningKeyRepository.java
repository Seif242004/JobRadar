package com.jobradar.identity.infra.persistence;

import com.jobradar.identity.application.port.SigningKeyRepository;
import com.jobradar.identity.domain.SigningKey;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

interface JpaSigningKeyRepository extends Repository<SigningKey, String>, SigningKeyRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select k from SigningKey k where k.status = com.jobradar.identity.domain.KeyStatus.ACTIVE")
    Optional<SigningKey> findActiveForUpdate();

    @Override
    @Query("""
            select k from SigningKey k
            where k.status = com.jobradar.identity.domain.KeyStatus.ACTIVE or k.retiredAt >= :retiredSince
            order by k.createdAt desc
            """)
    List<SigningKey> findPublished(@Param("retiredSince") Instant retiredSince);

    @Override
    @Modifying
    @Query("""
            delete from SigningKey k
            where k.status = com.jobradar.identity.domain.KeyStatus.RETIRED and k.retiredAt < :cutoff
            """)
    int deleteRetiredBefore(@Param("cutoff") Instant cutoff);
}
