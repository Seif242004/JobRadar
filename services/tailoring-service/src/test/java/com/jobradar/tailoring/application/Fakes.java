package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.AtsReportStore;
import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import com.jobradar.tailoring.domain.CvVersionStatus;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** In-memory adapters for the application layer's ports; the JDBC ones are covered by the IT. */
final class Fakes {

    private Fakes() {}

    /** Runs the callback with no transaction: these fakes need none. */
    static TransactionTemplate noTransactions() {
        return new TransactionTemplate(new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {}

            @Override
            public void rollback(TransactionStatus status) {}
        });
    }

    static final class Versions implements CvVersionStore {

        final Map<UUID, CvVersion> rows = new ConcurrentHashMap<>();

        @Override
        public void insert(CvVersion pending) {
            rows.put(pending.id(), pending);
        }

        @Override
        public CvVersion markReady(UUID id, TailoredCv r, Instant at) {
            CvVersion v = rows.get(id);
            CvVersion ready = new CvVersion(v.id(), v.userId(), v.postingId(), r.baseCvId(), r.bulletIds(),
                    r.headline(), r.ats().score(), r.ats().matched(), r.ats().missing(), r.pdfKey(), r.pageCount(),
                    r.renderer(), CvVersionStatus.READY, null, r.method(), r.model(), v.trigger(), v.postingTitle(),
                    v.companyName(), v.createdAt(), at);
            rows.put(id, ready);
            return ready;
        }

        @Override
        public CvVersion markFailed(UUID id, String error, Instant at) {
            CvVersion v = rows.get(id);
            CvVersion failed = new CvVersion(v.id(), v.userId(), v.postingId(), v.baseCvId(), v.bulletIds(),
                    v.headline(), null, null, null, null, null, null, CvVersionStatus.FAILED, error, null, null,
                    v.trigger(), v.postingTitle(), v.companyName(), v.createdAt(), at);
            rows.put(id, failed);
            return failed;
        }

        @Override
        public Optional<CvVersion> find(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public boolean hasLiveVersion(UUID userId, UUID postingId, Instant pendingSince) {
            return rows.values().stream().anyMatch(v -> v.userId().equals(userId) && v.postingId().equals(postingId)
                    && (v.status() == CvVersionStatus.READY
                            || v.status() == CvVersionStatus.PENDING && !v.createdAt().isBefore(pendingSince)));
        }

        @Override
        public List<CvVersion> list(UUID userId, UUID postingId, UUID afterId, int limit) {
            return rows.values().stream()
                    .filter(v -> v.userId().equals(userId))
                    .filter(v -> postingId == null || v.postingId().equals(postingId))
                    .filter(v -> afterId == null || v.id().compareTo(afterId) < 0)
                    .sorted(Comparator.comparing(CvVersion::id).reversed())
                    .limit(limit).toList();
        }

        @Override
        public int deleteByUser(UUID userId) {
            List<UUID> ids = rows.values().stream().filter(v -> v.userId().equals(userId)).map(CvVersion::id).toList();
            ids.forEach(rows::remove);
            return ids.size();
        }
    }

    static final class Reports implements AtsReportStore {

        record Row(UUID userId, UUID postingId, List<BaseCvScore> scores, Instant at) {}

        final List<Row> rows = new ArrayList<>();
        int replaced;

        @Override
        public void replace(UUID userId, UUID postingId, List<BaseCvScore> scores, Instant at) {
            rows.removeIf(r -> r.userId().equals(userId) && r.postingId().equals(postingId));
            rows.add(new Row(userId, postingId, scores, at));
            replaced++;
        }

        @Override
        public List<BaseCvScore> find(UUID userId, UUID postingId, Instant since) {
            return rows.stream().filter(r -> r.userId().equals(userId) && r.postingId().equals(postingId)
                    && !r.at().isBefore(since)).findFirst().map(Row::scores).orElse(List.of());
        }

        @Override
        public int deleteByUser(UUID userId) {
            int before = rows.size();
            rows.removeIf(r -> r.userId().equals(userId));
            return before - rows.size();
        }
    }

    static final class Requests implements TailorRequestStore {

        record Row(Stored stored, Instant at) {}

        final Map<String, Row> rows = new ConcurrentHashMap<>();
        /** Set to make the next save lose a race, as a concurrent request with the same key would. */
        Stored raceWinner;

        @Override
        public Optional<Stored> find(UUID userId, String key, Instant since) {
            return Optional.ofNullable(rows.get(userId + "|" + key)).filter(r -> !r.at().isBefore(since))
                    .map(Row::stored);
        }

        @Override
        public boolean save(UUID userId, String key, Stored stored, Instant at, Instant replaceBefore) {
            if (raceWinner != null) {
                rows.put(userId + "|" + key, new Row(raceWinner, at));
                raceWinner = null;
                return false;
            }
            Row existing = rows.get(userId + "|" + key);
            if (existing != null && !existing.at().isBefore(replaceBefore)) {
                return false;
            }
            rows.put(userId + "|" + key, new Row(stored, at));
            return true;
        }

        @Override
        public int deleteByUser(UUID userId) {
            List<String> keys = rows.keySet().stream().filter(k -> k.startsWith(userId + "|")).toList();
            keys.forEach(rows::remove);
            return keys.size();
        }
    }

    static final class Storage implements CvStorage {

        final Map<String, byte[]> objects = new ConcurrentHashMap<>();

        @Override
        public void put(String key, byte[] pdf) {
            objects.put(key, pdf);
        }

        @Override
        public Optional<InputStream> open(String key) {
            return Optional.ofNullable(objects.get(key)).map(ByteArrayInputStream::new);
        }

        @Override
        public int deletePrefix(String prefix) {
            List<String> keys = objects.keySet().stream().filter(k -> k.startsWith(prefix)).toList();
            keys.forEach(objects::remove);
            return keys.size();
        }
    }

    /** Answers prompts from a script, one reply (or exception) per call, and records each prompt. */
    static final class ScriptedChat implements ChatGateway {

        final List<Prompt> prompts = new ArrayList<>();
        private final Deque<Function<Prompt, Reply>> script = new ArrayDeque<>();

        ScriptedChat reply(String content) {
            script.add(p -> new Reply(content, "test-model"));
            return this;
        }

        ScriptedChat reply(Function<Prompt, String> content) {
            script.add(p -> new Reply(content.apply(p), "test-model"));
            return this;
        }

        ScriptedChat fail(RuntimeException e) {
            script.add(p -> {
                throw e;
            });
            return this;
        }

        @Override
        public Reply complete(Prompt prompt) {
            prompts.add(prompt);
            if (script.isEmpty()) {
                throw new AssertionError("unexpected chat call");
            }
            return script.poll().apply(prompt);
        }
    }
}
