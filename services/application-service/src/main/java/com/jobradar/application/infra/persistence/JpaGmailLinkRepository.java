package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.domain.GmailLink;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface JpaGmailLinkRepository extends Repository<GmailLink, UUID>, GmailLinkRepository {

    @Override
    @Modifying
    @Transactional
    @Query("delete from GmailLink g where g.userId = :userId")
    void deleteById(UUID userId);
}
