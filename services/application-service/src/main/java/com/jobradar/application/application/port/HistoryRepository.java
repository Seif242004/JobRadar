package com.jobradar.application.application.port;

import com.jobradar.application.domain.HistoryEntry;
import java.util.List;
import java.util.UUID;

/** The {@code application_event} table: rows are added and read, and only a step taken back is removed. */
public interface HistoryRepository {

    HistoryEntry save(HistoryEntry entry);

    List<HistoryEntry> findByApplicationIdOrderByOccurredAtAsc(UUID applicationId);

    void delete(HistoryEntry entry);

    List<HistoryEntry> findByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
