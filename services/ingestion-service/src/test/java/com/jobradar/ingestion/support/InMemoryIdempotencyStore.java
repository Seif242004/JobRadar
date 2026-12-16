package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.IdempotencyStore;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;

public class InMemoryIdempotencyStore implements IdempotencyStore {

    private record Entry(StoredResponse response, Instant at) {}

    private final Map<String, Entry> rows = new HashMap<>();

    @Override
    public Optional<StoredResponse> find(UUID userId, String key, Instant since) {
        Entry entry = rows.get(userId + "/" + key);
        return entry == null || entry.at().isBefore(since) ? Optional.empty() : Optional.of(entry.response());
    }

    @Override
    public void save(UUID userId, String key, StoredResponse response, Instant at, Instant replaceBefore) {
        Entry old = rows.get(userId + "/" + key);
        if (old != null && !old.at().isBefore(replaceBefore)) {
            throw new DuplicateKeyException("idempotency key " + key);
        }
        rows.put(userId + "/" + key, new Entry(response, at));
    }
}
