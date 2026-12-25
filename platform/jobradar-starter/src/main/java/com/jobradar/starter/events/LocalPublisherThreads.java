package com.jobradar.starter.events;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.AsyncConfigurer;

/**
 * The threads that hand a service's outbox events to the {@link LocalEventBus}: a few, with a queue, in
 * place of one per event.
 *
 * <p>Spring runs the hand-over as an {@code @Async} method and keeps its thread until the event has been
 * handled. On the shared virtual-thread executor a hundred sign-ups therefore left 3,000 threads parked,
 * each with its whole call stack on the heap, and a 512 MB host ran out of memory. An event waiting in
 * the queue is only the event. A few threads per service also give every service its turn: one with a
 * thousand events no longer stands in front of another's single one.
 */
class LocalPublisherThreads implements AsyncConfigurer, DisposableBean {

    static final int THREADS = 4;

    private final LocalEventBus bus;
    private final ThreadPoolExecutor threads;

    LocalPublisherThreads(LocalEventBus bus) {
        this.bus = bus;
        this.threads = new ThreadPoolExecutor(THREADS, THREADS, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                Thread.ofVirtual().name("local-publish-", 0).factory());
        this.threads.allowCoreThreadTimeOut(true);
    }

    @Override
    public Executor getAsyncExecutor() {
        return this::execute;
    }

    private void execute(Runnable handOver) {
        bus.announced(1);
        try {
            threads.execute(() -> {
                try {
                    handOver.run();
                } finally {
                    bus.announced(-1);
                }
            });
        } catch (RuntimeException e) {
            bus.announced(-1);
            throw e;
        }
    }

    int running() {
        return threads.getPoolSize();
    }

    /** Events still queued stay in the outbox, undelivered, and go out with the next catch-up. */
    @Override
    public void destroy() throws InterruptedException {
        List<Runnable> queued = new ArrayList<>();
        threads.getQueue().drainTo(queued);
        bus.announced(-queued.size());
        threads.shutdown();
        if (!threads.awaitTermination(2, TimeUnit.SECONDS)) {
            threads.shutdownNow();
        }
    }
}
