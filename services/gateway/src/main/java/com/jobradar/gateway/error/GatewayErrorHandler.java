package com.jobradar.gateway.error;

import com.jobradar.gateway.filter.RequestIdFilter;
import java.net.ConnectException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders errors that start in the gateway itself (no route, service unreachable, service too slow)
 * as RFC 9457 problem details, like every service does (docs/v2/06-api-contracts.md). A service that
 * cannot be reached answers 503, a connection that times out 504; neither leaks internal addresses.
 * Errors that a service returns are passed through untouched and never reach this handler.
 */
@Component
@Order(-2)
public class GatewayErrorHandler implements WebExceptionHandler {

    static final String TYPE_BASE = "https://jobradar.dev/problems/";

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    private final JsonMapper json;

    public GatewayErrorHandler(JsonMapper json) {
        this.json = json;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(error);
        }
        Problem problem = classify(error);
        String requestId = exchange.getAttribute(RequestIdFilter.ATTRIBUTE);
        if (problem.status().is5xxServerError()) {
            log.warn("{} {} failed with {} [requestId={}]: {}", exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath(), problem.status().value(), requestId, error.toString());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", URI.create(TYPE_BASE + problem.slug()).toString());
        body.put("title", problem.title());
        body.put("status", problem.status().value());
        body.put("detail", problem.detail());
        body.put("instance", exchange.getRequest().getPath().value());
        if (requestId != null) {
            body.put("requestId", requestId);
        }
        byte[] bytes = json.writeValueAsBytes(body);
        response.setStatusCode(problem.status());
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        response.getHeaders().setContentLength(bytes.length);
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    static Problem classify(Throwable error) {
        if (causedBy(error, ConnectException.class)) {
            return new Problem(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", "Service unavailable",
                    "The service behind this endpoint cannot be reached right now. Try again shortly.");
        }
        if (causedBy(error, TimeoutException.class)) {
            return new Problem(HttpStatus.GATEWAY_TIMEOUT, "gateway-timeout", "Gateway timeout",
                    "The service behind this endpoint did not answer in time.");
        }
        if (error instanceof ResponseStatusException status) {
            HttpStatusCode code = status.getStatusCode();
            HttpStatus known = HttpStatus.resolve(code.value());
            String title = known != null ? known.getReasonPhrase() : "Error";
            String slug = title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
            String detail = code.value() == HttpStatus.NOT_FOUND.value()
                    ? "No API endpoint matches this path."
                    : status.getReason() != null ? status.getReason() : title;
            return new Problem(code, slug, title, detail);
        }
        return new Problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal error",
                "The gateway could not handle this request.");
    }

    private static boolean causedBy(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }

    record Problem(HttpStatusCode status, String slug, String title, String detail) {}
}
