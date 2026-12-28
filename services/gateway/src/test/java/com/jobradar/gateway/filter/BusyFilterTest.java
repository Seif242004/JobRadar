package com.jobradar.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

class BusyFilterTest {

    private static final String SITE = "https://site.example";

    /** The requests being worked on, in the order they started. */
    private final List<String> started = Collections.synchronizedList(new ArrayList<>());
    private final List<Sinks.Empty<Void>> working = Collections.synchronizedList(new ArrayList<>());
    private final WebFilterChain slow = exchange -> Mono.defer(() -> {
        Sinks.Empty<Void> done = Sinks.empty();
        working.add(done);
        started.add(exchange.getRequest().getPath().value());
        return done.asMono();
    });

    private static BusyFilter filter(int limit, Duration maxWait) {
        return new BusyFilter(limit, maxWait, maxWait.multipliedBy(3), List.of(SITE));
    }

    private final List<Disposable> asked = new ArrayList<>();

    private MockServerWebExchange ask(BusyFilter filter, HttpMethod method, String path) {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(method, "http://api.example" + path).header("Origin", SITE));
        asked.add(filter.filter(exchange, slow).subscribe());
        return exchange;
    }

    private MockServerWebExchange ask(BusyFilter filter, String path) {
        return ask(filter, HttpMethod.GET, path);
    }

    private void waitFor(String... paths) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(started).containsExactly(paths));
    }

    @Test
    void theOnesBeyondTheLimitWaitTheirTurnInOrder() {
        BusyFilter filter = filter(2, Duration.ofMinutes(1));
        for (String path : List.of("/api/a", "/api/b", "/api/c", "/api/d")) {
            ask(filter, path);
        }
        assertThat(started).containsExactly("/api/a", "/api/b");

        working.get(1).tryEmitEmpty();
        waitFor("/api/a", "/api/b", "/api/c");
        working.get(0).tryEmitEmpty();
        waitFor("/api/a", "/api/b", "/api/c", "/api/d");
    }

    @Test
    void whoeverOpensTheAppGoesFirstButNeverKeepsTheOthersOut() {
        BusyFilter filter = filter(1, Duration.ofMinutes(1));
        for (String path : List.of("/api/busy", "/api/page1", "/api/page2", "/api/opening?parts=matches", "/api/opening",
                "/api/opening", "/api/opening", "/api/opening")) {
            ask(filter, path);
        }
        for (int i = 0; i < 7; i++) {
            int served = i;
            await().atMost(Duration.ofSeconds(5)).until(() -> working.size() > served);
            working.get(i).tryEmitEmpty();
        }
        waitFor("/api/busy", "/api/opening", "/api/opening", "/api/opening", "/api/page1", "/api/opening", "/api/opening",
                "/api/page2");
    }

    @Test
    void whoWaitsTooLongIsAskedToComeBackInAWayTheWebsiteCanRead() {
        BusyFilter filter = filter(1, Duration.ofMillis(100));
        ask(filter, "/api/a");
        MockServerWebExchange late = ask(filter, "/api/b");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(late.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(late.getResponse().getHeaders().getFirst(BusyFilter.HEADER)).isEqualTo("true");
        assertThat(Integer.parseInt(late.getResponse().getHeaders().getFirst("Retry-After"))).isBetween(3, 11);
        assertThat(late.getResponse().getHeaders().getAccessControlAllowOrigin()).isEqualTo(SITE);
        assertThat(started).containsExactly("/api/a");

        // Their place in the queue is gone with them.
        working.get(0).tryEmitEmpty();
        ask(filter, "/api/c");
        waitFor("/api/a", "/api/c");
    }

    @Test
    void aLongQueueTurnsPeopleAwayAtOnce() {
        BusyFilter filter = filter(1, Duration.ofMinutes(1));
        for (int i = 0; i <= BusyFilter.MAX_WAITING; i++) {
            assertThat(ask(filter, "/api/" + i).getResponse().getStatusCode()).isNull();
        }
        assertThat(ask(filter, "/api/last").getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void visitorsWhoLeaveGiveTheirPlaceBack() {
        BusyFilter filter = filter(1, Duration.ofMinutes(1));
        ask(filter, "/api/working");
        ask(filter, "/api/waiting");
        ask(filter, "/api/next");
        asked.get(1).dispose();
        asked.get(0).dispose();

        waitFor("/api/working", "/api/next");
    }

    @Test
    void onlyShortWorkTakesTurns() {
        BusyFilter filter = filter(1, Duration.ofMinutes(1));
        ask(filter, "/api/working");
        ask(filter, "/api/notifications/stream");
        ask(filter, "/actuator/health");
        ask(filter, HttpMethod.OPTIONS, "/api/matches");
        ask(filter, HttpMethod.POST, "/api/agent/1/messages");
        ask(filter, HttpMethod.POST, "/api/cv");
        assertThat(started).hasSize(6);

        ask(filter, HttpMethod.POST, "/api/auth/login");
        assertThat(started).hasSize(6);
    }

    @Test
    void keepsLiveStreamsToWhatMemoryAllows() {
        BusyFilter filter = filter(1, Duration.ofMinutes(1));
        for (int i = 0; i < BusyFilter.MAX_STREAMS; i++) {
            ask(filter, "/api/notifications/stream");
        }
        assertThat(started).hasSize(BusyFilter.MAX_STREAMS);

        MockServerWebExchange extra = ask(filter, "/api/notifications/stream");
        assertThat(extra.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(extra.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("300");

        asked.get(0).dispose();
        ask(filter, "/api/notifications/stream");
        assertThat(started).hasSize(BusyFilter.MAX_STREAMS + 1);
    }

    @Test
    void isOffUnlessConfigured() {
        BusyFilter filter = filter(0, Duration.ofMinutes(1));
        for (int i = 0; i < 20; i++) {
            ask(filter, "/api/matches");
        }
        assertThat(started).hasSize(20);
    }
}
