package com.jobradar.application.application.port;

import com.jobradar.application.domain.HistoryEntry;
import java.util.List;
import java.util.UUID;

/** The append-only {@code application_event} table: insert and read, nothing else. */
public interface HistoryRepository {

    HistoryEntry save(HistoryEntry entry);

    List<HistoryEntry> findByApplicationIdOrderByOccurredAtAsc(UUID applicationId);

    List<HistoryEntry> findByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
