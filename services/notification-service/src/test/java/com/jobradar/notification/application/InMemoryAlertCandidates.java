package com.jobradar.notification.application;

import com.jobradar.contracts.events.Band;
import com.jobradar.notification.application.port.AlertCandidateStore;
import com.jobradar.notification.domain.AlertCandidate;
import com.jobradar.notification.domain.AlertOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The correlation table's upsert semantics in memory (the SQL version is covered by NotificationFlowIT). */
final class InMemoryAlertCandidates implements AlertCandidateStore {

    record Key(UUID user, UUID posting) {}

    final Map<Key, AlertCandidate> rows = new HashMap<>();
    final Map<Key, Instant> rechecks = new HashMap<>();

    @Override
    public AlertCandidate recordMatch(UUID userId, UUID postingId, Band band, boolean eligible, Double fitScore,
            Instant postedAt, Instant now) {
        Key key = new Key(userId, postingId);
        AlertCandidate old = rows.get(key);
        AlertCandidate merged = new AlertCandidate(userId, postingId, band, eligible, fitScore,
                old != null && old.postedAt() != null ? old.postedAt() : postedAt,
                old != null && old.firstScoredAt() != null ? old.firstScoredAt() : now,
                old == null ? null : old.cvVersionId(), old == null ? null : old.atsScore(),
                old == null ? null : old.outcome());
        rows.put(key, merged);
        return merged;
    }

    @Override
    public AlertCandidate recordCv(UUID userId, UUID postingId, UUID cvVersionId, double atsScore, Instant now) {
        Key key = new Key(userId, postingId);
        AlertCandidate old = rows.get(key);
        AlertCandidate merged = old == null
                ? new AlertCandidate(userId, postingId, null, false, null, null, null, cvVersionId, atsScore, null)
                : new AlertCandidate(userId, postingId, old.band(), old.eligible(), old.fitScore(), old.postedAt(),
                        old.firstScoredAt(), cvVersionId, atsScore, old.outcome());
        rows.put(key, merged);
        return merged;
    }

    @Override
    public void markOutcome(UUID userId, UUID postingId, AlertOutcome outcome, Instant now) {
        Key key = new Key(userId, postingId);
        AlertCandidate c = rows.get(key);
        rows.put(key, new AlertCandidate(userId, postingId, c.band(), c.eligible(), c.fitScore(), c.postedAt(),
                c.firstScoredAt(), c.cvVersionId(), c.atsScore(), outcome));
        rechecks.remove(key);
    }

    @Override
    public void recheckAt(UUID userId, UUID postingId, Instant at) {
        Key key = new Key(userId, postingId);
        if (at == null) {
            rechecks.remove(key);
        } else {
            rechecks.put(key, at);
        }
    }

    @Override
    public List<AlertCandidate> claimDueForRecheck(Instant now, Duration lease, int limit) {
        List<AlertCandidate> due = new ArrayList<>();
        rechecks.forEach((key, at) -> {
            if (!at.isAfter(now) && due.size() < limit) {
                due.add(rows.get(key));
            }
        });
        due.forEach(c -> rechecks.put(new Key(c.userId(), c.postingId()), now.plus(lease)));
        return due;
    }

    @Override
    public int countNew(UUID userId, Band band, Instant since) {
        return (int) rows.values().stream()
                .filter(c -> c.userId().equals(userId) && c.band() == band && c.eligible()
                        && !c.firstScoredAt().isBefore(since))
                .count();
    }

    @Override
    public int purgeOlderThan(Instant cutoff) {
        return 0;
    }
}
