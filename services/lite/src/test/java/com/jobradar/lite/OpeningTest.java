package com.jobradar.lite;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.gateway.ratelimit.RateLimitConfig.RateLimiters;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.OpeningPart;
import com.jobradar.starter.web.SessionRenewal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.HandlerStrategies;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

class OpeningTest {

    private static final UUID USER = UUID.randomUUID();

    private static GenericApplicationContext service(String name, Function<OpeningPart.Request, Map<String, Object>> read) {
        GenericApplicationContext context = new GenericApplicationContext();
        context.registerBean(JsonMapper.class, () -> JsonMapper.builder().build());
        context.registerBean(OpeningPart.class, () -> new OpeningPart() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Map<String, Object> read(Request request) {
                return read.apply(request);
            }
        });
        context.refresh();
        return context;
    }

    private final Opening opening = new Opening(List.of(
            service("profile", r -> Map.of("profile", Map.of("id", r.userId(), "since", LocalDate.of(2026, 12, 27)))),
            service("sources", r -> {
                throw new IllegalStateException("database asleep");
            }),
            service("matches", r -> r.seen() == null
                    ? Map.of("matches", List.of(r.postedWithinDays()))
                    : Map.of("matchesTag", r.seen())),
            renewing()));

    /** The identity service's part: one good token, any other is refused. */
    private static GenericApplicationContext renewing() {
        GenericApplicationContext context = new GenericApplicationContext();
        context.registerBean(JsonMapper.class, () -> JsonMapper.builder().build());
        context.registerBean(SessionRenewal.class, () -> token -> {
            if (!"good".equals(token)) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid-refresh-token", "Signed out", "Sign in again");
            }
            return new SessionRenewal.Renewed(USER, Map.of("accessToken", "a", "refreshToken", "b"));
        });
        context.refresh();
        return context;
    }

    private WebTestClient client(boolean allowed) {
        RateLimiter<Object> limiter = new RateLimiter<>() {
            @Override
            public Mono<Response> isAllowed(String routeId, String id) {
                assertThat(id).isIn("user:" + USER, "ip:1.2.3.4");
                return Mono.just(new Response(allowed, Map.of()));
            }

            @Override
            public Map<String, Object> getConfig() {
                return Map.of();
            }

            @Override
            public Class<Object> getConfigClass() {
                return Object.class;
            }

            @Override
            public Object newConfig() {
                return new Object();
            }
        };
        WebFilter signedIn = (exchange, chain) -> chain.filter(new ServerWebExchangeDecorator(exchange) {
            @Override
            @SuppressWarnings("unchecked")
            public <T extends Principal> Mono<T> getPrincipal() {
                return Mono.just((T) (Principal) USER::toString);
            }
        });
        return WebTestClient.bindToRouterFunction(opening.route(new RateLimiters(limiter, limiter),
                        exchange -> Mono.just("ip:1.2.3.4")))
                .handlerStrategies(HandlerStrategies.builder().webFilter(signedIn).build())
                .build();
    }

    private String ask(String query) {
        byte[] body = client(true).get().uri(Opening.PATH + query).exchange().expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        return new String(body, StandardCharsets.UTF_8);
    }

    @Test
    void answersThePartsAskedForInOneObject() {
        assertThat(opening.names()).containsExactlyInAnyOrder("profile", "sources", "matches");
        Map<?, ?> all = new JsonMapper().readValue(ask("?parts=profile,matches&days=14"), Map.class);
        assertThat(all.get("matches")).isEqualTo(List.of(14));
        assertThat(((Map<?, ?>) all.get("profile")).get("id")).isEqualTo(USER.toString());
        assertThat(ask("?parts=matches&days=14&seen=abc")).isEqualTo("{\"matchesTag\":\"abc\"}");
    }

    @Test
    void leavesOutAPartThatFailsAndKeepsTheRest() {
        assertThat(ask("?parts=sources,matches&days=7")).isEqualTo("{\"matches\":[7]}");
        assertThat(ask("?parts=sources")).isEqualTo("{}");
        assertThat(ask("?parts=nothing")).isEqualTo("{}");
    }

    private WebTestClient.ResponseSpec comeBack(String query, String token, boolean allowed) {
        return client(allowed).post().uri(Opening.RETURN_PATH + query).bodyValue(Map.of("refreshToken", token)).exchange();
    }

    @Test
    void comingBackRenewsTheSessionAndOpensInOneAnswer() {
        Map<?, ?> all = comeBack("?parts=profile,sources,matches", "good", true).expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody(Map.class).returnResult().getResponseBody();
        assertThat(all.get("accessToken")).isEqualTo("a");
        assertThat(all.get("refreshToken")).isEqualTo("b");
        Map<?, ?> opening = (Map<?, ?>) all.get("opening");
        assertThat(opening.get("matches")).isEqualTo(List.of(OpeningPart.OWN_LIMIT));
        assertThat(((Map<?, ?>) opening.get("profile")).get("id")).isEqualTo(USER.toString());
        assertThat(opening.containsKey("sources")).isFalse();
    }

    @Test
    void aRefusedSessionSaysSoAndAPlainRefreshIsLeftToItsService() {
        comeBack("?parts=matches", "old", true).expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.type").isEqualTo(ApiException.TYPE_BASE + "invalid-refresh-token");
        comeBack("?parts=matches&days=soon", "good", true).expectStatus().isBadRequest();
        comeBack("?parts=matches", "good", false).expectStatus().isEqualTo(429);
        comeBack("", "good", true).expectStatus().isNotFound();
    }

    @Test
    void refusesNonsenseAndTooManyRequests() {
        client(true).get().uri(Opening.PATH + "?parts=matches&days=soon").exchange().expectStatus().isBadRequest();
        client(false).get().uri(Opening.PATH + "?parts=matches").exchange().expectStatus().isEqualTo(429);
    }
}
