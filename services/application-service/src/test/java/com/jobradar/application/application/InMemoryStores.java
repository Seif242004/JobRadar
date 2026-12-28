package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.CvVersionRegistry;
import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.IdempotencyStore;
import com.jobradar.application.application.port.OAuthStateRepository;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.application.domain.GmailLink;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.application.domain.OAuthState;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory adapters with the same semantics as the SQL ones (the send ledger's claim rules, the cap
 * count, keyset paging), so the use cases are tested as a whole without a database. The SQL itself is
 * covered by ApplicationFlowIT.
 */
final class InMemoryStores {

    private InMemoryStores() {}

    static final class Applications implements ApplicationRepository {
        final Map<UUID, Application> rows = new LinkedHashMap<>();
        Ledger ledger;

        @Override
        public Optional<Application> findByIdAndUserId(UUID id, UUID userId) {
            return Optional.ofNullable(rows.get(id)).filter(a -> a.userId().equals(userId));
        }

        @Override
        public Optional<Application> findByUserIdAndPostingId(UUID userId, UUID postingId) {
            return rows.values().stream().filter(a -> a.userId().equals(userId) && a.postingId().equals(postingId))
                    .findFirst();
        }

        @Override
        public List<Application> page(UUID userId, ApplicationStatus status, UUID beforeId, int limit) {
            return rows.values().stream()
                    .filter(a -> a.userId().equals(userId))
                    .filter(a -> status == null || a.status() == status)
                    .filter(a -> beforeId == null || a.id().compareTo(beforeId) < 0)
                    .sorted(Comparator.comparing(Application::id).reversed())
                    .limit(limit)
                    .toList();
        }

        @Override
        public List<Application> findAllByUserId(UUID userId) {
            return rows.values().stream().filter(a -> a.userId().equals(userId)).toList();
        }

        @Override
        public long countEmailApprovalsSince(UUID userId, Instant since) {
            return rows.values().stream()
                    .filter(a -> a.userId().equals(userId) && a.channel() == ApplyChannel.EMAIL)
                    .filter(a -> a.approvedAt() != null && !a.approvedAt().isBefore(since))
                    .count();
        }

        @Override
        public List<Application> findApprovedWithSentLedger(int limit) {
            return rows.values().stream()
                    .filter(a -> a.status() == ApplicationStatus.APPROVED)
                    .filter(a -> ledger != null && ledger.state(a.id()).orElse(null) == SendLedger.State.SENT)
                    .limit(limit).toList();
        }

        @Override
        public List<Application> findInterviewsToRemind(Instant from, Instant to, int limit) {
            return rows.values().stream().filter(Application::interviewReminderDue)
                    .filter(a -> a.interviewAt().isAfter(from) && !a.interviewAt().isAfter(to))
                    .sorted(Comparator.comparing(Application::interviewAt)).limit(limit).toList();
        }

        @Override
        public Application save(Application application) {
            rows.put(application.id(), application);
            return application;
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.values().removeIf(a -> a.userId().equals(userId));
        }
    }

    static final class History implements HistoryRepository {
        final List<HistoryEntry> rows = new ArrayList<>();

        @Override
        public HistoryEntry save(HistoryEntry entry) {
            rows.add(entry);
            return entry;
        }

        @Override
        public List<HistoryEntry> findByApplicationIdOrderByOccurredAtAsc(UUID applicationId) {
            return rows.stream().filter(e -> e.applicationId().equals(applicationId))
                    .sorted(Comparator.comparing(HistoryEntry::occurredAt)).toList();
        }

        @Override
        public void delete(HistoryEntry entry) {
            rows.remove(entry);
        }

        @Override
        public List<HistoryEntry> findByUserId(UUID userId) {
            return rows.stream().filter(e -> e.userId().equals(userId)).toList();
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.removeIf(e -> e.userId().equals(userId));
        }
    }

    static final class FollowUps implements FollowUpRepository {
        final Map<UUID, FollowUp> rows = new LinkedHashMap<>();

        @Override
        public FollowUp save(FollowUp followUp) {
            rows.put(followUp.id(), followUp);
            return followUp;
        }

        @Override
        public Optional<FollowUp> findByIdAndUserId(UUID id, UUID userId) {
            return Optional.ofNullable(rows.get(id)).filter(f -> f.userId().equals(userId));
        }

        @Override
        public List<FollowUp> findByApplicationIdAndStatusIn(UUID applicationId, Collection<FollowUpStatus> statuses) {
            return rows.values().stream()
                    .filter(f -> f.applicationId().equals(applicationId) && statuses.contains(f.status())).toList();
        }

        @Override
        public List<FollowUp> findByUserIdAndStatusOrderByDueAtAsc(UUID userId, FollowUpStatus status) {
            return rows.values().stream().filter(f -> f.userId().equals(userId) && f.status() == status)
                    .sorted(Comparator.comparing(FollowUp::dueAt)).toList();
        }

        @Override
        public int markDue(Instant now) {
            int changed = 0;
            for (FollowUp f : rows.values()) {
                FollowUpStatus before = f.status();
                f.markDue(now);
                changed += before != f.status() ? 1 : 0;
            }
            return changed;
        }

        @Override
        public int cancelOpen(UUID applicationId, Instant now) {
            int changed = 0;
            for (FollowUp f : rows.values()) {
                if (f.applicationId().equals(applicationId) && f.isOpen()) {
                    f.cancel(now);
                    changed++;
                }
            }
            return changed;
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.values().removeIf(f -> f.userId().equals(userId));
        }
    }

    /** The same claim rules as the {@code insert ... on conflict ... where state = 'FAILED'} statement. */
    static final class Ledger implements SendLedger {
        record Row(UUID userId, State state, int attempts, String sender, String messageId, String error) {}

        final Map<UUID, Row> rows = new HashMap<>();

        @Override
        public Claim claim(UUID applicationId, UUID userId, String sender, Instant now) {
            Row row = rows.get(applicationId);
            if (row == null || row.state() == State.FAILED) {
                rows.put(applicationId, new Row(userId, State.IN_FLIGHT, row == null ? 1 : row.attempts() + 1, sender,
                        null, null));
                return Claim.CLAIMED;
            }
            return switch (row.state()) {
                case SENT -> Claim.ALREADY_SENT;
                case UNCERTAIN -> Claim.UNCERTAIN;
                case IN_FLIGHT, FAILED -> Claim.IN_FLIGHT;
            };
        }

        @Override
        public void markSent(UUID applicationId, String messageId, Instant now) {
            finish(applicationId, State.SENT, messageId, null);
        }

        @Override
        public void markFailed(UUID applicationId, String error, Instant now) {
            finish(applicationId, State.FAILED, null, error);
        }

        @Override
        public void markUncertain(UUID applicationId, String error, Instant now) {
            finish(applicationId, State.UNCERTAIN, null, error);
        }

        @Override
        public void confirmSent(UUID applicationId, Instant now) {
            Row row = rows.get(applicationId);
            if (row != null && row.state() == State.UNCERTAIN) {
                rows.put(applicationId, new Row(row.userId(), State.SENT, row.attempts(), row.sender(), null,
                        "confirmed by the user"));
            }
        }

        private void finish(UUID applicationId, State state, String messageId, String error) {
            Row row = rows.get(applicationId);
            if (row != null && row.state() == State.IN_FLIGHT) {
                rows.put(applicationId, new Row(row.userId(), state, row.attempts(), row.sender(), messageId, error));
            }
        }

        @Override
        public Optional<State> state(UUID applicationId) {
            return Optional.ofNullable(rows.get(applicationId)).map(Row::state);
        }

        @Override
        public int expireInFlight(Instant before, Instant now) {
            int changed = 0;
            for (Map.Entry<UUID, Row> e : rows.entrySet()) {
                if (e.getValue().state() == State.IN_FLIGHT) {
                    Row r = e.getValue();
                    e.setValue(new Row(r.userId(), State.UNCERTAIN, r.attempts(), r.sender(), null, "stuck"));
                    changed++;
                }
            }
            return changed;
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.values().removeIf(r -> r.userId().equals(userId));
        }
    }

    static final class CvVersions implements CvVersionRegistry {
        record Ref(UUID cvVersionId, UUID userId, UUID postingId, Instant at) {}

        final List<Ref> rows = new ArrayList<>();

        @Override
        public void record(UUID cvVersionId, UUID userId, UUID postingId, double atsScore, Instant now) {
            if (rows.stream().noneMatch(r -> r.cvVersionId().equals(cvVersionId))) {
                rows.add(new Ref(cvVersionId, userId, postingId, now));
            }
        }

        @Override
        public boolean belongsTo(UUID cvVersionId, UUID userId) {
            return rows.stream().anyMatch(r -> r.cvVersionId().equals(cvVersionId) && r.userId().equals(userId));
        }

        @Override
        public Optional<UUID> latestFor(UUID userId, UUID postingId) {
            return rows.stream().filter(r -> r.userId().equals(userId) && r.postingId().equals(postingId))
                    .max(Comparator.comparing(Ref::at)).map(Ref::cvVersionId);
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.removeIf(r -> r.userId().equals(userId));
        }
    }

    static final class GmailLinks implements GmailLinkRepository {
        final Map<UUID, GmailLink> rows = new HashMap<>();

        @Override
        public Optional<GmailLink> findById(UUID userId) {
            return Optional.ofNullable(rows.get(userId));
        }

        @Override
        public boolean existsById(UUID userId) {
            return rows.containsKey(userId);
        }

        @Override
        public GmailLink save(GmailLink link) {
            rows.put(link.userId(), link);
            return link;
        }

        @Override
        public void deleteById(UUID userId) {
            rows.remove(userId);
        }
    }

    static final class OAuthStates implements OAuthStateRepository {
        final Map<String, OAuthState> rows = new HashMap<>();

        @Override
        public OAuthState save(OAuthState state) {
            rows.put(state.state(), state);
            return state;
        }

        @Override
        public Optional<OAuthState> findById(String state) {
            return Optional.ofNullable(rows.get(state));
        }

        @Override
        public void delete(OAuthState state) {
            rows.remove(state.state());
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.values().removeIf(s -> s.userId().equals(userId));
        }

        @Override
        public int deleteExpired(Instant now) {
            int before = rows.size();
            rows.values().removeIf(s -> s.isExpired(now));
            return before - rows.size();
        }
    }

    static final class IdempotencyKeys implements IdempotencyStore {
        final Map<String, Entry> rows = new HashMap<>();

        private static String id(UUID userId, String key) {
            return userId + "|" + key;
        }

        @Override
        public boolean begin(UUID userId, String key, String requestHash, Instant now) {
            return rows.putIfAbsent(id(userId, key), new Entry(requestHash, null, null, now)) == null;
        }

        @Override
        public Optional<Entry> find(UUID userId, String key) {
            return Optional.ofNullable(rows.get(id(userId, key)));
        }

        @Override
        public void complete(UUID userId, String key, int status, String body) {
            Entry e = Objects.requireNonNull(rows.get(id(userId, key)));
            rows.put(id(userId, key), new Entry(e.requestHash(), status, body, e.createdAt()));
        }

        @Override
        public void release(UUID userId, String key) {
            rows.remove(id(userId, key));
        }

        @Override
        public int purgeOlderThan(Instant before) {
            int size = rows.size();
            rows.values().removeIf(e -> e.createdAt().isBefore(before));
            return size - rows.size();
        }

        @Override
        public void deleteByUserId(UUID userId) {
            rows.keySet().removeIf(k -> k.startsWith(userId + "|"));
        }
    }
}
