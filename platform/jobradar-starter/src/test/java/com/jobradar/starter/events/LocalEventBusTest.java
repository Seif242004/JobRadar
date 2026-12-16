package com.jobradar.starter.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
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
        assertThat(held).isCompletedWithValue(null);
        assertThat(a.records).containsExactly("t1/k={\"x\":1}");
        assertThat(b.strings).containsExactly("{\"x\":1}");

        assertThat(bus.publish("t2", "k", "two")).isCompletedWithValue(null);
        assertThat(a.records).hasSize(1);
        assertThat(b.strings).containsExactly("{\"x\":1}", "two");
    }

    @Test
    void retriesAFailingListenerBeforeGivingUp() throws Exception {
        Recorder a = new Recorder();
        a.failuresLeft = 2;
        bus.subscribe("a", List.of("t"), a, Recorder.class.getDeclaredMethod("onRecord", ConsumerRecord.class));
        bus.open();

        assertThat(bus.publish("t", "k", "v")).isCompletedWithValue(null);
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
        assertThat(done).isCompletedExceptionally();
        assertThat(ok.strings).containsExactly("v");
    }

    @Test
    void stopsDeliveringToAServiceThatUnsubscribed() throws Exception {
        Recorder a = new Recorder();
        bus.subscribe("a", List.of("t"), a, Recorder.class.getDeclaredMethod("onString", String.class));
        bus.open();
        bus.unsubscribe("a");

        assertThat(bus.publish("t", "k", "v")).isCompletedWithValue(null);
        assertThat(a.strings).isEmpty();
    }
}
