package com.jobradar.application.infra.persistence;

import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.domain.HistoryEntry;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface JpaHistoryRepository extends Repository<HistoryEntry, UUID>, HistoryRepository {

    @Override
    @Modifying
    @Transactional
    @Query("delete from HistoryEntry h where h.userId = :userId")
    void deleteByUserId(UUID userId);
}
