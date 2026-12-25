package com.jobradar.lite;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

class CatchUpTest {

    private static final Instant NOW = Instant.parse("2026-12-18T18:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /** An outbox of {@code size} events, the given age each, that records which ones went out again. */
    static final class FakeOutbox implements IncompleteEventPublications {
        final List<EventPublication> waiting = new ArrayList<>();
        final List<UUID> resent = new ArrayList<>();
        final List<String> log;
        final String name;

        FakeOutbox(String name, int size, Duration age, List<String> log) {
            this.name = name;
            this.log = log;
            for (int i = 0; i < size; i++) {
                waiting.add(publication(NOW.minus(age)));
            }
        }

        @Override
        public void resubmitIncompletePublications(Predicate<EventPublication> filter) {
            // Like Modulith: check one, send it, then check the next.
            waiting.stream().filter(filter).forEach(p -> {
                resent.add(p.getIdentifier());
                log.add(name);
            });
        }

        @Override
        public void resubmitIncompletePublicationsOlderThan(Duration duration) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void resubmitIncompletePublications(ResubmissionOptions options) {
            throw new UnsupportedOperationException();
        }
    }

    static EventPublication publication(Instant date) {
        UUID id = UUID.randomUUID();
        return new EventPublication() {
            @Override
            public UUID getIdentifier() {
                return id;
            }

            @Override
            public Object getEvent() {
                return "event";
            }

            @Override
            public Instant getPublicationDate() {
                return date;
            }

            @Override
            public Optional<Instant> getCompletionDate() {
                return Optional.empty();
            }

            @Override
            public Status getStatus() {
                return Status.PUBLISHED;
            }

            @Override
            public Instant getLastResubmissionDate() {
                return null;
            }

            @Override
            public int getCompletionAttempts() {
                return 0;
            }
        };
    }

    @Test
    void ingestionGoesFirstAndEachServiceSendsAtMostItsLimit() {
        List<String> order = new ArrayList<>();
        FakeOutbox matching = new FakeOutbox("matching", 10, Duration.ofHours(3), order);
        FakeOutbox ingestion = new FakeOutbox("ingestion", 10, Duration.ofHours(3), order);
        CatchUp catchUp = new CatchUp(List.of(new CatchUp.Outbox("matching", matching),
                new CatchUp.Outbox("ingestion", ingestion)), 4, 2, () -> 0, NOW.plusSeconds(600), CLOCK);

        catchUp.run();

        assertThat(order).containsExactly("ingestion", "ingestion", "ingestion", "ingestion",
                "matching", "matching", "matching", "matching");
        assertThat(catchUp.leftOver()).isTrue();
        assertThat(catchUp.finished()).isTrue();
    }

    @Test
    void anotherRoundSendsThisPassesFailedEventsToo() throws InterruptedException {
        FakeOutbox fresh = new FakeOutbox("ingestion", 3, Duration.ofSeconds(30), new ArrayList<>());
        CatchUp catchUp = new CatchUp(List.of(new CatchUp.Outbox("ingestion", fresh)), 400, 2, () -> 0,
                NOW.plusSeconds(600), CLOCK);
        catchUp.run();
        assertThat(fresh.resent).isEmpty();

        catchUp.again();
        catchUp.join(Duration.ofSeconds(10));

        assertThat(fresh.resent).hasSize(3);
        assertThat(catchUp.finished()).isTrue();
    }

    @Test
    void leavesThisPassesOwnEventsToTheBus() {
        List<String> order = new ArrayList<>();
        FakeOutbox fresh = new FakeOutbox("ingestion", 3, Duration.ofSeconds(30), order);
        CatchUp catchUp = new CatchUp(List.of(new CatchUp.Outbox("ingestion", fresh)), 400, 2, () -> 0,
                NOW.plusSeconds(600), CLOCK);

        catchUp.run();

        assertThat(fresh.resent).isEmpty();
        assertThat(catchUp.leftOver()).isFalse();
    }

    @Test
    void sendsNothingOnceItsTimeIsUp() {
        List<String> order = new ArrayList<>();
        FakeOutbox ingestion = new FakeOutbox("ingestion", 3, Duration.ofHours(3), order);
        CatchUp catchUp = new CatchUp(List.of(new CatchUp.Outbox("ingestion", ingestion)), 400, 2, () -> 0,
                NOW, CLOCK);

        catchUp.run();

        assertThat(ingestion.resent).isEmpty();
        assertThat(catchUp.leftOver()).isTrue();
    }

    @Test
    void waitsForRoomOnTheBusBeforeTheNextEvent() {
        List<String> order = new ArrayList<>();
        FakeOutbox ingestion = new FakeOutbox("ingestion", 3, Duration.ofHours(3), order);
        AtomicInteger busy = new AtomicInteger(5);
        AtomicInteger reads = new AtomicInteger();
        // Full for the first few reads, then free.
        CatchUp catchUp = new CatchUp(List.of(new CatchUp.Outbox("ingestion", ingestion)), 400, 2, () -> {
            if (reads.incrementAndGet() > 3) {
                busy.set(0);
            }
            return busy.get();
        }, NOW.plusSeconds(600), CLOCK);

        catchUp.run();

        assertThat(ingestion.resent).hasSize(3);
        assertThat(reads.get()).isGreaterThan(3);
    }

    @Test
    void isNotFinishedWhileWhatItSentIsStillBeingDelivered() {
        CatchUp catchUp = new CatchUp(List.of(), 400, 2, () -> 1, NOW.plusSeconds(600), CLOCK);

        catchUp.run();

        assertThat(catchUp.finished()).isFalse();
    }
}
