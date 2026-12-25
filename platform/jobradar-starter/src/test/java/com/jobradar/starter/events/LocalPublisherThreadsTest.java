package com.jobradar.starter.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LocalPublisherThreadsTest {

    private final LocalEventBus bus = LocalEventBus.get();
    private final LocalPublisherThreads threads = new LocalPublisherThreads(bus);

    @AfterEach
    void stop() throws Exception {
        threads.destroy();
        bus.reset();
    }

    @Test
    void manyWaitingEventsNeedOnlyAFewThreadsAndAllCountAsInFlight() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch handled = new CountDownLatch(500);
        for (int i = 0; i < 500; i++) {
            threads.getAsyncExecutor().execute(() -> {
                await(release);
                handled.countDown();
            });
        }

        assertThat(threads.running()).isEqualTo(LocalPublisherThreads.THREADS);
        assertThat(bus.inFlight()).isEqualTo(500);

        release.countDown();
        assertThat(handled.await(10, TimeUnit.SECONDS)).isTrue();
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> bus.inFlight() == 0);
    }

    @Test
    void closingTheServiceForgetsWhatWasStillQueued() throws Exception {
        for (int i = 0; i < 20; i++) {
            threads.getAsyncExecutor().execute(() -> await(new CountDownLatch(1)));
        }

        threads.destroy();

        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> bus.inFlight() == 0);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
