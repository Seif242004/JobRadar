package com.jobradar.gateway.filter;

import com.jobradar.gateway.config.GatewayProperties;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

/**
 * Keeps a small server answering when more people open the app at once than it can serve. Without it every
 * request was started straight away and all of them got slower together: with 100 people opening the app
 * within a minute on a tenth of a CPU, nearly every request ran into the browser's timeout and the work done
 * for it was thrown away. Now {@code jobradar.gateway.max-in-flight} requests are worked on at a time and the
 * others wait their turn, which costs nothing. Who would wait too long is asked to come back in a few seconds
 * (503, {@code Retry-After}, {@link #HEADER}), which the web app does by itself.
 *
 * <p>Someone waiting for the app to open sees nothing yet, while someone turning a page still has the last one in
 * front of them, so {@link #FIRST} go ahead of the rest. Every {@value #FAIR}th place goes to the longest waiting
 * of the others, or a stream of newcomers would keep them out.
 *
 * <p>Only short work takes turns: reads, sign-ins and profile or match changes. Live streams, the copilot and
 * CV tailoring mostly wait for something else and would hold a place for minutes. Runs first, before the
 * token check, so that turning someone away costs next to nothing. Off (0) unless configured.
 */
@Component
public class BusyFilter implements WebFilter, Ordered {

    public static final String HEADER = "X-JobRadar-Busy";
    /** Before {@link RequestSizeLimitFilter} and security. */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

    private static final String STREAM = "/api/notifications/stream";

    /** What the first screen waits for. */
    static final List<String> FIRST = List.of("/api/auth/", "/api/opening");
    static final int FAIR = 4;

    static final int MAX_WAITING = 200;
    /**
     * Live notification streams open at once. Each keeps two connections and their buffers in memory for as long
     * as the page is open: with 1,000 of them the small heap was full and the server did little but clean it up.
     * Without a stream the web app shows the same notifications a few minutes later.
     */
    static final int MAX_STREAMS = 150;
    static final int STREAM_RETRY_SECONDS = 300;
    /** Longer than this and the visitor has likely given up; the web app then tries again. */
    static final Duration MAX_WAIT = Duration.ofSeconds(20);
    /**
     * For {@link #FIRST}. Coming back means the end of the queue again, and with 100 people opening the app within
     * a minute most were sent there twice. Render closes a connection that is quiet for 100 seconds.
     */
    static final Duration FIRST_WAIT = Duration.ofSeconds(75);

    private static final class Visitor {
        private final Sinks.Empty<Void> turn = Sinks.empty();
        private final boolean first;
        private boolean admitted;
        private boolean gone;

        private Visitor(boolean first) {
            this.first = first;
        }
    }

    private static final class Busy extends RuntimeException {
        private Busy() {
            super("too many requests at once", null, false, false);
        }
    }

    private final int limit;
    private final Duration maxWait;
    private final Duration firstWait;
    private final List<String> origins;
    /** Both guarded by {@code waiting}. */
    private final ArrayDeque<Visitor> waiting = new ArrayDeque<>();
    private final ArrayDeque<Visitor> waitingFirst = new ArrayDeque<>();
    private int handedOver;
    private int working;
    private final AtomicInteger streams = new AtomicInteger();

    @Autowired
    public BusyFilter(@Value("${jobradar.gateway.max-in-flight:0}") int limit, GatewayProperties properties) {
        this(limit, MAX_WAIT, FIRST_WAIT, properties.allowedOrigins());
    }

    BusyFilter(int limit, Duration maxWait, Duration firstWait, List<String> origins) {
        this.limit = limit;
        this.maxWait = maxWait;
        this.firstWait = firstWait;
        this.origins = origins;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (limit > 0 && exchange.getRequest().getPath().value().equals(STREAM)) {
            if (streams.incrementAndGet() > MAX_STREAMS) {
                streams.decrementAndGet();
                return turnAway(exchange, STREAM_RETRY_SECONDS);
            }
            return chain.filter(exchange).doFinally(end -> streams.decrementAndGet());
        }
        if (limit <= 0 || !takesTurns(exchange.getRequest())) {
            return chain.filter(exchange);
        }
        return Mono.usingWhen(Mono.defer(() -> enter(goesFirst(exchange.getRequest()))), visitor -> chain.filter(exchange), this::leave)
                .onErrorResume(Busy.class, busy ->
                        // Spread out, or everyone turned away together would come back together.
                        turnAway(exchange, ThreadLocalRandom.current().nextInt(3, 12)));
    }

    private static boolean takesTurns(ServerHttpRequest request) {
        String path = request.getPath().pathWithinApplication().value();
        if (!path.startsWith("/api/") || path.endsWith("/stream") || request.getMethod() == HttpMethod.OPTIONS) {
            return false;
        }
        return request.getMethod() == HttpMethod.GET || path.startsWith("/api/auth/") || path.startsWith("/api/profile/")
                || path.startsWith("/api/matches/");
    }

    private static boolean goesFirst(ServerHttpRequest request) {
        String path = request.getPath().pathWithinApplication().value();
        return FIRST.stream().anyMatch(path::startsWith);
    }

    /** Gives the visitor once it is their turn. */
    private Mono<Visitor> enter(boolean first) {
        Visitor visitor = new Visitor(first);
        synchronized (waiting) {
            if (working < limit) {
                working++;
                visitor.admitted = true;
                return Mono.just(visitor);
            }
            if (waiting.size() + waitingFirst.size() >= MAX_WAITING) {
                return Mono.error(new Busy());
            }
            (first ? waitingFirst : waiting).add(visitor);
        }
        return visitor.turn.asMono()
                // On another thread: the one that lets someone in is finishing an answer of its own.
                .publishOn(Schedulers.parallel())
                .thenReturn(visitor)
                .timeout(first ? firstWait : maxWait, Mono.error(Busy::new))
                .doOnCancel(() -> giveUp(visitor))
                .doOnError(e -> giveUp(visitor));
    }

    /** The visitor left the queue; a place given to them at that very moment goes to the next. */
    private void giveUp(Visitor visitor) {
        boolean hadPlace;
        synchronized (waiting) {
            if (visitor.gone) {
                return;
            }
            visitor.gone = true;
            (visitor.first ? waitingFirst : waiting).remove(visitor);
            hadPlace = visitor.admitted;
        }
        if (hadPlace) {
            admitNext();
        }
    }

    private Mono<Void> leave(Visitor visitor) {
        return Mono.fromRunnable(() -> {
            synchronized (waiting) {
                if (visitor.gone) {
                    return;
                }
                visitor.gone = true;
            }
            admitNext();
        });
    }

    /** Hands a freed place to whoever waited longest, those opening the app first. */
    private void admitNext() {
        Visitor next;
        synchronized (waiting) {
            boolean others = waitingFirst.isEmpty() || (++handedOver % FAIR == 0 && !waiting.isEmpty());
            next = (others ? waiting : waitingFirst).poll();
            if (next == null) {
                working--;
                return;
            }
            next.admitted = true;
        }
        next.turn.tryEmitEmpty();
    }

    private Mono<Void> turnAway(ServerWebExchange exchange, int retryAfterSeconds) {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.set(HEADER, "true");
        headers.set(HttpHeaders.RETRY_AFTER, Integer.toString(retryAfterSeconds));
        // This runs before the CORS rules, and a browser hides an answer without them from the web app.
        String origin = exchange.getRequest().getHeaders().getOrigin();
        if (origin != null && origins.contains(origin)) {
            headers.setAccessControlAllowOrigin(origin);
            headers.setAccessControlAllowCredentials(true);
            headers.setAccessControlExposeHeaders(List.of(HEADER, HttpHeaders.RETRY_AFTER));
            headers.add(HttpHeaders.VARY, HttpHeaders.ORIGIN);
        }
        exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
