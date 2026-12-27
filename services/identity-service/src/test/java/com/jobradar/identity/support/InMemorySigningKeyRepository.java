package com.jobradar.identity.support;

import com.jobradar.identity.application.port.SigningKeyRepository;
import com.jobradar.identity.domain.KeyStatus;
import com.jobradar.identity.domain.SigningKey;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Enforces the one-active-key rule like the partial unique index does. */
public class InMemorySigningKeyRepository implements SigningKeyRepository {

    private final Map<String, SigningKey> rows = new LinkedHashMap<>();

    public void deleteAll() {
        rows.clear();
    }

    @Override
    public SigningKey save(SigningKey key) {
        boolean anotherActive = rows.values().stream()
                .anyMatch(k -> k.isActive() && !k.kid().equals(key.kid()));
        if (key.isActive() && anotherActive) {
            throw new IllegalStateException("two ACTIVE signing keys");
        }
        rows.put(key.kid(), key);
        return key;
    }

    @Override
    public Optional<SigningKey> findActiveForUpdate() {
        return rows.values().stream().filter(SigningKey::isActive).findFirst();
    }

    @Override
    public List<SigningKey> findPublished(Instant retiredSince) {
        return rows.values().stream()
                .filter(k -> k.status() == KeyStatus.ACTIVE || !k.retiredAt().isBefore(retiredSince))
                .sorted(Comparator.comparing(SigningKey::createdAt).reversed())
                .toList();
    }

    @Override
    public int deleteRetiredBefore(Instant cutoff) {
        int before = rows.size();
        rows.values().removeIf(k -> k.status() == KeyStatus.RETIRED && k.retiredAt().isBefore(cutoff));
        return before - rows.size();
    }

    @Override
    public void flush() {
        // nothing buffered
    }

    public List<SigningKey> all() {
        return List.copyOf(rows.values());
    }
}
