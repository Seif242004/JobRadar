package com.jobradar.tailoring.infra.http;

import com.jobradar.tailoring.application.port.DownstreamException;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Turns HTTP failures into {@link DownstreamException}s with a reason the caller can act on. */
final class Downstream {

    private Downstream() {}

    static <T> T call(String service, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw new DownstreamException(service, reason(e.getStatusCode().value()),
                    "HTTP " + e.getStatusCode().value(), e);
        } catch (ResourceAccessException e) {
            // Connection refused, timeout: the service is not there right now.
            throw new DownstreamException(service, DownstreamException.UNAVAILABLE, e.getMessage(), e);
        } catch (RestClientException e) {
            throw new DownstreamException(service, DownstreamException.ERROR, e.getMessage(), e);
        }
    }

    static String reason(int status) {
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return DownstreamException.BUDGET_EXHAUSTED;
        }
        if (status == HttpStatus.SERVICE_UNAVAILABLE.value() || status == HttpStatus.BAD_GATEWAY.value()
                || status == HttpStatus.GATEWAY_TIMEOUT.value()) {
            return DownstreamException.UNAVAILABLE;
        }
        return DownstreamException.ERROR;
    }
}
