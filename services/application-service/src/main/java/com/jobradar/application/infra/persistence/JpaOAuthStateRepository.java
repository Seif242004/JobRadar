package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.OAuthStateRepository;
import com.jobradar.application.domain.OAuthState;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface JpaOAuthStateRepository extends Repository<OAuthState, String>, OAuthStateRepository {

    @Override
    @Modifying
    @Transactional
    @Query("delete from OAuthState s where s.userId = :userId")
    void deleteByUserId(UUID userId);

    @Override
    @Modifying
    @Transactional
    @Query("delete from OAuthState s where s.expiresAt <= :now")
    int deleteExpired(Instant now);
}
