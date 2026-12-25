package com.jobradar.lite;

import com.jobradar.starter.events.LocalEventBus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;

/**
 * The refresh job's catch-up on events that earlier runs left undelivered, one service after another.
 *
 * <p>Spring Modulith can deliver every incomplete event again while a service starts, and the refresh
 * job used to let it. That marks each event in the database one by one before the next service may
 * start, so a backlog made start-up itself slow: on 2026-12-18 about 8,000 waiting events took
 * ingestion and matching 10 to 15 minutes to start, the job's 20-minute limit stopped every pass before
 * matching had handled a single new posting, and each pass left a bigger backlog for the next.
 *
 * <p>Instead, the services now start without looking at old events, the bus opens, the sources are
 * fetched, and this sends the old events again in the background: at most {@link #perService} per
 * service per pass, the next one only when the bus has room, and none once {@code stopAt} has passed.
 * Ingestion goes first, so waiting postings reach matching before alerts about older matches go out.
 * What is left over waits for the next pass.
 */
final class CatchUp {

    private static final Logger log = LoggerFactory.getLogger(CatchUp.class);

    /** Ingestion first: its events bring new postings to matching, everything else follows from those. */
    static final List<String> ORDER = List.of("ingestion", "profile", "identity", "matching", "tailoring",
            "application", "notification", "agent", "llm-gateway");

    /** Events younger than this belong to the running pass and are being delivered already. */
    static final Duration MIN_AGE = Duration.ofMinutes(2);

    private static final long WAIT_MILLIS = 50;

    /** One service's outbox. */
    record Outbox(String service, IncompleteEventPublications publications) {
    }

    private final List<Outbox> outboxes;
    private final int perService;
    private final int maxInFlight;
    private final IntSupplier inFlight;
    private final Instant stopAt;
    private final Clock clock;
    private volatile boolean done;
    private volatile boolean leftOver;
    private volatile Duration minAge = MIN_AGE;
    private Thread thread;

    CatchUp(List<Outbox> outboxes, int perService, int maxInFlight, IntSupplier inFlight, Instant stopAt,
            Clock clock) {
        this.outboxes = outboxes.stream()
                .sorted((a, b) -> Integer.compare(rank(a.service()), rank(b.service())))
                .toList();
        this.perService = perService;
        this.maxInFlight = Math.max(1, maxInFlight);
        this.inFlight = inFlight;
        this.stopAt = stopAt;
        this.clock = clock;
    }

    /** For the launcher: every running service that keeps an outbox, against the shared bus. */
    static CatchUp forServices(List<Outbox> outboxes, int perService, Instant stopAt) {
        // Twice the delivery slots: enough that a slot never waits for the next event, few enough that a
        // backlog never becomes a crowd of waiting threads.
        int maxInFlight = 2 * Math.max(1, Integer.getInteger("jobradar.events.local.concurrency", 2));
        return new CatchUp(outboxes, perService, maxInFlight, LocalEventBus.get()::inFlight, stopAt,
                Clock.systemUTC());
    }

    static Optional<Outbox> outbox(String service,
            org.springframework.beans.factory.ListableBeanFactory beans) {
        return Optional.ofNullable(beans.getBeanProvider(IncompleteEventPublications.class).getIfAvailable())
                .map(publications -> new Outbox(service, publications));
    }

    /** Starts the catch-up on its own thread and returns at once. */
    CatchUp start() {
        thread = Thread.ofPlatform().daemon().name("refresh-catch-up").start(this::run);
        return this;
    }

    /**
     * One more round, this pass's own events included. For when the pass is otherwise over and the bus is
     * idle: what is still undelivered then has failed, usually because something was busy for a moment.
     */
    void again() {
        done = false;
        minAge = Duration.ZERO;
        start();
    }

    /** True once every service has had its turn (or the time ran out) and nothing sent is still going. */
    boolean finished() {
        return done && inFlight.getAsInt() == 0;
    }

    void run() {
        try {
            for (Outbox outbox : outboxes) {
                if (!clock.instant().isBefore(stopAt)) {
                    log.info("Catch-up: out of time before {}", outbox.service());
                    leftOver = true;
                    break;
                }
                int sent = resend(outbox);
                if (sent > 0) {
                    log.info("Catch-up: sent {} older event(s) of {} again", sent, outbox.service());
                }
                if (sent >= perService) {
                    leftOver = true;
                }
            }
            if (leftOver) {
                // The refresh workflow looks for this line to start the next pass soon, not in an hour.
                log.info("Catch-up: more older events wait; the next pass carries on");
            }
        } catch (RuntimeException e) {
            log.warn("Catch-up stopped early: {}", e.getMessage());
        } finally {
            done = true;
        }
    }

    /** @return how many events of this service went out again */
    int resend(Outbox outbox) {
        AtomicInteger sent = new AtomicInteger();
        Instant youngest = clock.instant().minus(minAge);
        // Modulith checks this filter for one event, then sends it, then checks the next: so the filter
        // can wait for room on the bus and stop the round once the limit or the time is reached.
        outbox.publications().resubmitIncompletePublications((EventPublication publication) -> {
            if (sent.get() >= perService || !clock.instant().isBefore(stopAt)
                    || !publication.getPublicationDate().isBefore(youngest)) {
                return false;
            }
            awaitRoom();
            sent.incrementAndGet();
            return true;
        });
        return sent.get();
    }

    private void awaitRoom() {
        while (inFlight.getAsInt() >= maxInFlight && clock.instant().isBefore(stopAt)) {
            try {
                Thread.sleep(WAIT_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Catch-up interrupted", e);
            }
        }
    }

    /** True when this pass stopped with older events still waiting (its limit or its time ran out). */
    boolean leftOver() {
        return leftOver;
    }

    /** For tests: waits for the catch-up thread to end. */
    void join(Duration limit) throws InterruptedException {
        if (thread != null) {
            thread.join(limit);
        }
    }

    private static int rank(String service) {
        int i = ORDER.indexOf(service);
        return i < 0 ? ORDER.size() : i;
    }
}
