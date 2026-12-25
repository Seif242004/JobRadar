package com.jobradar.starter.events;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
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
 * envelope queues it; a delivery then calls every subscriber of the topic, exactly like separate Kafka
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
 * lite launcher sets it one below the pool size) run at once, oldest first; the others wait in a queue.
 * Without the limit a backlog of a thousand postings becomes a thousand listeners at once: every one of
 * them waits for one of a service's two database connections, most time out, and the heap fills with
 * their half-done work until a 512 MB host is killed. And a waiting message is only its text: when each
 * one waited on the thread that published it, the parked threads of a hundred sign-ups filled the heap.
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
    /** Messages waiting for their turn, and how many workers are taking them; both guarded by {@code waiting}. */
    private final ArrayDeque<Pending> waiting = new ArrayDeque<>();
    private int workers;
    /** Deliveries started and not yet over, held ones included once the bus is open. */
    private final AtomicInteger inFlight = new AtomicInteger();
    /** Events on their way here, from the moment their publisher queued them until they were handled. */
    private final AtomicInteger announced = new AtomicInteger();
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
        // They join the queue, so the caller (the launcher's main thread) goes straight on. Delivering a
        // large backlog here, one event after another, kept a refresh from ever reaching its fetch and its
        // time limit.
        held.forEach(this::enqueue);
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
        Pending message = new Pending(topic, key, value, done);
        if (delivering.get()) {
            // A listener publishing in turn holds a worker already: deliver here, or it could wait on itself.
            inFlight.incrementAndGet();
            deliver(message);
        } else {
            enqueue(message);
        }
        return done;
    }

    private void enqueue(Pending message) {
        inFlight.incrementAndGet();
        synchronized (waiting) {
            waiting.add(message);
            if (workers == CONCURRENCY) {
                return;
            }
            workers++;
        }
        Thread.ofVirtual().name("local-bus-", offsets.get()).start(this::work);
    }

    /** Delivers waiting messages until none is left. */
    private void work() {
        delivering.set(Boolean.TRUE);
        while (true) {
            Pending next;
            synchronized (waiting) {
                next = waiting.poll();
                if (next == null) {
                    workers--;
                    return;
                }
            }
            deliver(next);
        }
    }

    /** Counts events a publisher has queued but not handed over yet; see {@link LocalPublisherThreads}. */
    void announced(int change) {
        announced.addAndGet(change);
    }

    /**
     * Deliveries going on or waiting for their turn. The refresh job reads this to know when the older events
     * it sent again have all been handled, and to send the next one only once there is room.
     */
    public int inFlight() {
        // An announced event is counted in both once it is handed over, so the larger number is the total.
        return Math.max(inFlight.get(), announced.get());
    }

    /** For tests: how many deliveries may run at once. */
    static int concurrency() {
        return CONCURRENCY;
    }

    /** Calls the subscribers and tells the publisher how it went; never throws, so a worker lives on. */
    private void deliver(Pending message) {
        CompletableFuture<Void> done = message.done();
        Throwable failure = null;
        try {
            deliver(message.topic(), message.key(), message.value());
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            // Count the delivery as over before anyone waiting on it wakes up.
            inFlight.decrementAndGet();
        }
        try {
            if (failure == null) {
                done.complete(null);
            } else {
                done.completeExceptionally(failure);
            }
        } catch (RuntimeException e) {
            log.warn("Recording the outcome of a {} event failed: {}", message.topic(), e.getMessage());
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
        synchronized (waiting) {
            waiting.clear();
        }
        inFlight.set(0);
        announced.set(0);
    }
}
