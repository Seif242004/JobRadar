package com.jobradar.lite;

import com.jobradar.gateway.ratelimit.RateLimitConfig.RateLimiters;
import com.jobradar.starter.web.OpeningPart;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/opening?parts=profile,matches&days=21&seen=...}: what the radar shows when the app opens, in
 * one answer. All services run in this JVM, so their parts are called directly instead of over HTTP; see
 * {@link OpeningPart}. The gateway's own security has checked the token before this runs.
 *
 * <p>A part that fails is left out and the web app asks its service the usual way, which then says what is
 * wrong. A deploy without this address (one container per service) answers 404 and the web app does the same.
 */
final class Opening {

    static final String PATH = "/api/opening";

    private static final Logger log = LoggerFactory.getLogger(Opening.class);

    /** A part and the JSON rules of the service it belongs to. */
    private record Source(OpeningPart part, JsonMapper json) {}

    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final Scheduler scheduler = Schedulers.fromExecutorService(threads, "opening");

    /** Takes the parts of every service that has one. */
    Opening(List<? extends ApplicationContext> services) {
        for (ApplicationContext service : services) {
            for (OpeningPart part : service.getBeansOfType(OpeningPart.class).values()) {
                sources.put(part.name(), new Source(part, service.getBean(JsonMapper.class)));
            }
        }
    }

    Set<String> names() {
        return Set.copyOf(sources.keySet());
    }

    RouterFunction<ServerResponse> route(RateLimiters limiters) {
        return RouterFunctions.route(RequestPredicates.GET(PATH), request -> request.principal()
                .map(Principal::getName)
                .flatMap(user -> limiters.user().isAllowed("opening", "user:" + user)
                        .flatMap(limit -> limit.isAllowed()
                                ? answer(user, request)
                                : ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS).build())));
    }

    private Mono<ServerResponse> answer(String user, ServerRequest request) {
        OpeningPart.Request asked;
        try {
            asked = new OpeningPart.Request(UUID.fromString(user),
                    request.queryParam("days").map(Integer::parseInt).orElse(21), request.queryParam("seen").orElse(null));
        } catch (IllegalArgumentException e) {
            return ServerResponse.badRequest().build();
        }
        List<String> parts = List.of(request.queryParam("parts").orElse("").split(","));
        return Mono.fromCallable(() -> read(parts, asked))
                .subscribeOn(scheduler)
                .flatMap(body -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON)
                        .header("Cache-Control", "no-store").bodyValue(body));
    }

    /** The parts side by side, each written by its own service's rules. */
    byte[] read(List<String> parts, OpeningPart.Request asked) throws InterruptedException {
        List<Future<byte[]>> pending = new ArrayList<>();
        for (Map.Entry<String, Source> entry : sources.entrySet()) {
            if (parts.contains(entry.getKey())) {
                pending.add(threads.submit(() -> fields(entry.getValue(), asked)));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024);
        out.write('{');
        for (Future<byte[]> part : pending) {
            try {
                byte[] fields = part.get();
                if (fields.length > 0 && out.size() > 1) {
                    out.write(',');
                }
                out.writeBytes(fields);
            } catch (java.util.concurrent.ExecutionException e) {
                log.warn("a part of the opening answer failed; the web app asks for it on its own: {}",
                        e.getCause().toString());
            }
        }
        out.write('}');
        return out.toByteArray();
    }

    private static byte[] fields(Source source, OpeningPart.Request asked) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(4 * 1024);
        source.part().read(asked).forEach((name, value) -> {
            if (out.size() > 0) {
                out.write(',');
            }
            out.writeBytes(("\"" + name + "\":").getBytes(StandardCharsets.UTF_8));
            out.writeBytes(source.json().writeValueAsBytes(value));
        });
        return out.toByteArray();
    }

    void close() {
        threads.shutdownNow();
    }
}
