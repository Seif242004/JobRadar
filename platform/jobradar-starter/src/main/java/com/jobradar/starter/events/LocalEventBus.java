package com.jobradar.starter.events;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An in-process stand-in for Kafka, shared by every service running in the same JVM (the one-process
 * "lite" deploy, see docs/v2/21-free-split-deploy.md).
 *
 * <p>Each {@code @KafkaListener} method of each running service subscribes to its topics. Publishing an
 * envelope calls every subscriber of the topic on the publisher's thread, exactly like separate Kafka
 * consumer groups would each receive it. The returned future completes only when every subscriber has
 * handled the message, so Spring Modulith keeps the outbox publication incomplete when any of them
 * fails and republishes it on the next start. Consumers are idempotent (they record handled event ids),
 * so a redelivery to the subscribers that already succeeded is harmless.
 *
 * <p>Until {@link #open()} is called, published messages are held: services start one after another,
 * and an event republished by the first one must still reach the listeners of the ones that start
 * after it.
 *
 * <p>At most {@code jobradar.events.local.concurrency} deliveries (a system property, 2 by default; the
 * lite launcher sets it one below the pool size) run at once; other publishers wait their turn. Each outbox publication arrives on its own (virtual)
 * thread, so without this limit a backlog of a thousand postings becomes a thousand listeners at once:
 * every one of them waits for one of a service's two database connections, most time out, and the
 * heap fills with their half-done work until a 512 MB host is killed.
 */
public final class LocalEventBus {

    private static final Logger log = LoggerFactory.getLogger(LocalEventBus.class);
    // Read before INSTANCE is built: static fields are set in order, and the constructor needs this one.
    private static final int CONCURRENCY = Math.max(1, Integer.getInteger("jobradar.events.local.concurrency", 2));
    private static final LocalEventBus INSTANCE = new LocalEventBus();
    private static final int ATTEMPTS = 3;

    /** One listener method of one running service. */
    record Subscription(String owner, List<String> topics, Object bean, Method method) {
        boolean wants(String topic) {
            return topics.contains(topic);
        }
    }

    private record Pending(String topic, String key, String value, CompletableFuture<Void> done) {
    }

    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final List<Pending> pending = new ArrayList<>();
    private final AtomicLong offsets = new AtomicLong();
    private final Semaphore slots = new Semaphore(CONCURRENCY, true);
    /** Deliveries started and not yet over, held ones included once the bus is open. */
    private final AtomicInteger inFlight = new AtomicInteger();
    /** True on a thread already delivering, so a listener that publishes in turn never waits on itself. */
    private final ThreadLocal<Boolean> delivering = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private volatile boolean open;

    private LocalEventBus() {
    }

    public static LocalEventBus get() {
        return INSTANCE;
    }

    void subscribe(String owner, List<String> topics, Object bean, Method method) {
        method.setAccessible(true);
        subscriptions.add(new Subscription(owner, List.copyOf(topics), bean, method));
        log.debug("{} listens to {} with {}", owner, topics, method);
    }

    /** Drops every subscription of a service whose context is closing. */
    void unsubscribe(String owner) {
        subscriptions.removeIf(s -> s.owner().equals(owner));
    }

    public boolean isOpen() {
        return open;
    }

    /** Starts delivering, first the messages held while services were still starting. */
    public void open() {
        List<Pending> held;
        synchronized (pending) {
            if (open) {
                return;
            }
            open = true;
            held = new ArrayList<>(pending);
            pending.clear();
        }
        if (!held.isEmpty()) {
            log.info("Delivering {} event(s) published while services were starting", held.size());
        }
        // Each held event goes out on its own virtual thread, in turn with every other delivery, so the
        // caller (the launcher's main thread) goes straight on. Delivering a large backlog here, one
        // event after another, kept a refresh from ever reaching its fetch and its time limit.
        for (Pending p : held) {
            inFlight.incrementAndGet();
            Thread.ofVirtual().name("local-bus-held-", 0).start(
                    () -> complete(p.done(), () -> deliverInTurn(p.topic(), p.key(), p.value())));
        }
    }

    /** Delivers {@code value} to every subscriber of {@code topic}; see the class comment. */
    public CompletableFuture<Void> publish(String topic, String key, String value) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        synchronized (pending) {
            if (!open) {
                pending.add(new Pending(topic, key, value, done));
                return done;
            }
        }
        inFlight.incrementAndGet();
        complete(done, () -> deliverInTurn(topic, key, value));
        return done;
    }

    /**
     * Deliveries going on or waiting for a slot. The refresh job reads this to know when the older events
     * it sent again have all been handled, and to send the next one only once there is room.
     */
    public int inFlight() {
        return inFlight.get();
    }

    /** {@link #deliver} once a delivery slot is free; a thread that already holds one goes straight on. */
    private void deliverInTurn(String topic, String key, String value) {
        if (delivering.get()) {
            deliver(topic, key, value);
            return;
        }
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to deliver a " + topic + " event", e);
        }
        delivering.set(Boolean.TRUE);
        try {
            deliver(topic, key, value);
        } finally {
            delivering.remove();
            slots.release();
        }
    }

    /** For tests: how many deliveries may run at once. */
    static int concurrency() {
        return CONCURRENCY;
    }

    private void complete(CompletableFuture<Void> done, Runnable work) {
        RuntimeException failure = null;
        try {
            work.run();
        } catch (RuntimeException e) {
            failure = e;
        } finally {
            // Count the delivery as over before anyone waiting on it wakes up.
            inFlight.decrementAndGet();
        }
        if (failure == null) {
            done.complete(null);
        } else {
            done.completeExceptionally(failure);
        }
    }

    private void deliver(String topic, String key, String value) {
        RuntimeException failure = null;
        for (Subscription s : subscriptions) {
            if (!s.wants(topic)) {
                continue;
            }
            try {
                invokeWithRetries(s, topic, key, value);
            } catch (RuntimeException e) {
                // Keep delivering to the others; the publication stays incomplete and is retried later.
                log.error("{} failed to handle a {} event after {} attempts: {}", s.owner(), topic, ATTEMPTS,
                        e.getMessage(), e);
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void invokeWithRetries(Subscription s, String topic, String key, String value) {
        for (int attempt = 1; ; attempt++) {
            try {
                invoke(s, topic, key, value);
                return;
            } catch (RuntimeException e) {
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
                sleep(250L * attempt);
            }
        }
    }

    private void invoke(Subscription s, String topic, String key, String value) {
        Class<?> parameter = s.method().getParameterTypes()[0];
        Object argument = ConsumerRecord.class.isAssignableFrom(parameter)
                ? new ConsumerRecord<>(topic, 0, offsets.incrementAndGet(), key, value)
                : value;
        try {
            s.method().invoke(s.bean(), argument);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw cause instanceof RuntimeException runtime ? runtime : new IllegalStateException(cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** For tests: forget every subscription and hold messages again. */
    void reset() {
        subscriptions.clear();
        synchronized (pending) {
            pending.clear();
            open = false;
        }
        inFlight.set(0);
    }
}
