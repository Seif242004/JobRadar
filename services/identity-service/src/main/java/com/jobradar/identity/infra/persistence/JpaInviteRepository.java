package com.jobradar.identity.infra.persistence;

import com.jobradar.identity.application.port.InviteRepository;
import com.jobradar.identity.domain.Invite;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

interface JpaInviteRepository extends Repository<Invite, String>, InviteRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invite i where i.code = :code")
    Optional<Invite> findByCodeForUpdate(@Param("code") String code);

    @Override
    default List<Invite> findPage(Instant cursorCreatedAt, String cursorCode, int limit) {
        return cursorCreatedAt == null
                ? findFirstPage(Limit.of(limit))
                : findPageAfter(cursorCreatedAt, cursorCode, Limit.of(limit));
    }

    @Query("select i from Invite i order by i.createdAt desc, i.code desc")
    List<Invite> findFirstPage(Limit limit);

    /** Keyset pagination: strictly after the cursor row in (createdAt desc, code desc) order. */
    @Query("""
            select i from Invite i
            where i.createdAt < :createdAt or (i.createdAt = :createdAt and i.code < :code)
            order by i.createdAt desc, i.code desc
            """)
    List<Invite> findPageAfter(@Param("createdAt") Instant createdAt, @Param("code") String code, Limit limit);
}
