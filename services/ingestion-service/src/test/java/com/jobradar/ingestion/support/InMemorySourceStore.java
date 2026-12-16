package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.SourceStore;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class InMemorySourceStore implements SourceStore {

    private final Map<String, SourceDefinition> rows = new LinkedHashMap<>();
    public final Map<String, Instant> leases = new HashMap<>();
    private final Set<String> paused = new HashSet<>();

    public InMemorySourceStore(SourceDefinition... sources) {
        for (SourceDefinition source : sources) {
            rows.put(source.key(), source);
        }
    }

    @Override
    public List<SourceDefinition> findAll() {
        return rows.values().stream().map(this::effective).toList();
    }

    @Override
    public Optional<SourceDefinition> findByKey(String key) {
        return Optional.ofNullable(rows.get(key)).map(this::effective);
    }

    /** As the JDBC store reads it back: a paused source comes back with enabled = false. */
    private SourceDefinition effective(SourceDefinition s) {
        return paused.contains(s.key()) ? new SourceDefinition(s.key(), s.type(), s.config(), false, s.schedule(),
                s.rateLimitPerMinute(), s.lastRunAt(), s.blockedUntil()) : s;
    }

    @Override
    public void setPaused(String key, boolean pause) {
        if (pause) {
            paused.add(key);
        } else {
            paused.remove(key);
        }
    }

    @Override
    public Set<String> pausedKeys() {
        return Set.copyOf(paused);
    }

    @Override
    public void upsert(SourceDefinition s) {
        SourceDefinition old = rows.get(s.key());
        rows.put(s.key(), new SourceDefinition(s.key(), s.type(), s.config(), s.enabled(), s.schedule(),
                s.rateLimitPerMinute(), old == null ? null : old.lastRunAt(), old == null ? null : old.blockedUntil()));
    }

    @Override
    public boolean tryAcquireLease(String key, Instant now, Instant leaseUntil) {
        Instant held = leases.get(key);
        if (held != null && held.isAfter(now)) {
            return false;
        }
        leases.put(key, leaseUntil);
        SourceDefinition s = rows.get(key);
        rows.put(key, new SourceDefinition(s.key(), s.type(), s.config(), s.enabled(), s.schedule(),
                s.rateLimitPerMinute(), now, s.blockedUntil()));
        return true;
    }

    @Override
    public void releaseLease(String key) {
        leases.remove(key);
    }

    @Override
    public void blockUntil(String key, Instant until) {
        SourceDefinition s = rows.get(key);
        rows.put(key, new SourceDefinition(s.key(), s.type(), s.config(), s.enabled(), s.schedule(),
                s.rateLimitPerMinute(), s.lastRunAt(), until));
    }
}
