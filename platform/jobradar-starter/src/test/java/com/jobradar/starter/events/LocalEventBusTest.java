package com.jobradar.starter.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LocalEventBusTest {

    private final LocalEventBus bus = LocalEventBus.get();

    static class Recorder {
        final List<String> records = new ArrayList<>();
        final List<String> strings = new ArrayList<>();
        int failuresLeft;

        void onRecord(ConsumerRecord<String, String> record) {
            if (failuresLeft-- > 0) {
                throw new IllegalStateException("not yet");
            }
            records.add(record.topic() + "/" + record.key() + "=" + record.value());
        }

        void onString(String value) {
            strings.add(value);
        }

        void broken(String value) {
            throw new IllegalArgumentException("broken");
        }
    }

    @AfterEach
    void reset() {
        bus.reset();
    }

    @Test
    void holdsMessagesUntilOpenedThenDeliversToEverySubscriberOfTheTopic() throws Exception {
        Recorder a = new Recorder();
        Recorder b = new Recorder();
        bus.subscribe("a", List.of("t1"), a, Recorder.class.getDeclaredMethod("onRecord", ConsumerRecord.class));
        bus.subscribe("b", List.of("t1", "t2"), b, Recorder.class.getDeclaredMethod("onString", String.class));

        CompletableFuture<Void> held = bus.publish("t1", "k", "{\"x\":1}");
        assertThat(held).isNotDone();
        assertThat(a.records).isEmpty();

        bus.open();
        assertThat(held.get(5, TimeUnit.SECONDS)).isNull();
        assertThat(a.records).containsExactly("t1/k={\"x\":1}");
        assertThat(b.strings).containsExactly("{\"x\":1}");

        assertThat(bus.publish("t2", "k", "two")).succeedsWithin(5, TimeUnit.SECONDS);
        assertThat(a.records).hasSize(1);
        assertThat(b.strings).containsExactly("{\"x\":1}", "two");
    }

    @Test
    void openingDoesNotWaitForTheHeldEventsToBeDelivered() throws Exception {
        Gate gate = new Gate();
        bus.subscribe("slow", List.of("t"), gate, Gate.class.getDeclaredMethod("onString", String.class));
        CompletableFuture<Void> held = bus.publish("t", "k", "v");

        bus.open(); // returns while the listener is still blocked
        assertThat(gate.entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(held).isNotDone();

        gate.release.countDown();
        assertThat(held.get(5, TimeUnit.SECONDS)).isNull();
    }

    public static class Gate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        public void onString(String value) throws InterruptedException {
            entered.countDown();
            release.await(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void retriesAFailingListenerBeforeGivingUp() throws Exception {
        Recorder a = new Recorder();
        a.failuresLeft = 2;
        bus.subscribe("a", List.of("t"), a, Recorder.class.getDeclaredMethod("onRecord", ConsumerRecord.class));
        bus.open();

        assertThat(bus.publish("t", "k", "v")).succeedsWithin(5, TimeUnit.SECONDS);
        assertThat(a.records).containsExactly("t/k=v");
    }

    @Test
    void failsThePublicationWhenAListenerKeepsFailingButStillDeliversToTheOthers() throws Exception {
        Recorder ok = new Recorder();
        Recorder bad = new Recorder();
        bus.subscribe("bad", List.of("t"), bad, Recorder.class.getDeclaredMethod("broken", String.class));
        bus.subscribe("ok", List.of("t"), ok, Recorder.class.getDeclaredMethod("onString", String.class));
        bus.open();

        CompletableFuture<Void> done = bus.publish("t", "k", "v");
        assertThat(done).failsWithin(5, TimeUnit.SECONDS);
        assertThat(ok.strings).containsExactly("v");
    }

    @Test
    void stopsDeliveringToAServiceThatUnsubscribed() throws Exception {
        Recorder a = new Recorder();
        bus.subscribe("a", List.of("t"), a, Recorder.class.getDeclaredMethod("onString", String.class));
        bus.open();
        bus.unsubscribe("a");

        assertThat(bus.publish("t", "k", "v")).succeedsWithin(5, TimeUnit.SECONDS);
        assertThat(a.strings).isEmpty();
    }

    static class Slow {
        final AtomicInteger running = new AtomicInteger();
        final AtomicInteger peak = new AtomicInteger();

        void handle(String value) throws InterruptedException {
            peak.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(20);
            running.decrementAndGet();
        }
    }

    @Test
    void runsAtMostTheConfiguredNumberOfDeliveriesAtOnce() throws Exception {
        Slow slow = new Slow();
        bus.subscribe("slow", List.of("t"), slow, Slow.class.getDeclaredMethod("handle", String.class));
        bus.open();

        List<CompletableFuture<Void>> all = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 40; i++) {
                String value = "v" + i;
                all.add(CompletableFuture.supplyAsync(() -> bus.publish("t", "k", value), executor)
                        .thenCompose(f -> f));
            }
            CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
        }
        assertThat(slow.peak.get()).isBetween(1, LocalEventBus.concurrency());
    }

    @Test
    void publishingDoesNotHoldThePublisherWhileOthersAreDelivered() throws Exception {
        Gate gate = new Gate();
        bus.subscribe("slow", List.of("t"), gate, Gate.class.getDeclaredMethod("onString", String.class));
        bus.open();

        // On this one thread: each publish returns although the first listener is still busy.
        List<CompletableFuture<Void>> all = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            all.add(bus.publish("t", "k", "v" + i));
        }
        assertThat(bus.inFlight()).isEqualTo(1_000);

        gate.release.countDown();
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
        assertThat(bus.inFlight()).isZero();
    }

    static class Republisher {
        LocalEventBus bus;
        final List<String> seen = new ArrayList<>();

        void first(String value) {
            // A listener that publishes again on the same thread must not wait for its own slot.
            bus.publish("second", "k", value + "!").join();
        }

        void second(String value) {
            seen.add(value);
        }
    }

    @Test
    void aListenerThatPublishesInTurnDoesNotWaitOnItself() throws Exception {
        Republisher r = new Republisher();
        r.bus = bus;
        bus.subscribe("r1", List.of("first"), r, Republisher.class.getDeclaredMethod("first", String.class));
        bus.subscribe("r2", List.of("second"), r, Republisher.class.getDeclaredMethod("second", String.class));
        bus.open();

        assertThat(bus.publish("first", "k", "v")).succeedsWithin(5, TimeUnit.SECONDS);
        assertThat(r.seen).containsExactly("v!");
    }

    @Test
    void countsDeliveriesUntilTheyAreOver() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Object slow = new Object() {
            @SuppressWarnings("unused")
            void onString(String value) throws InterruptedException {
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
            }
        };
        bus.subscribe("slow", List.of("t"), slow, slow.getClass().getDeclaredMethod("onString", String.class));
        CompletableFuture<Void> held = bus.publish("t", "k", "v");
        assertThat(bus.inFlight()).isZero();

        bus.open();
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(bus.inFlight()).isEqualTo(1);

        release.countDown();
        held.get(5, TimeUnit.SECONDS);
        assertThat(bus.inFlight()).isZero();
    }
}
