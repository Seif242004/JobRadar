package com.jobradar.application.infra.http;

import com.jobradar.application.application.port.DownstreamException;
import java.util.function.Supplier;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Turns every HTTP failure of a downstream call into a {@link DownstreamException} naming the service. */
final class Downstream {

    private Downstream() {}

    static <T> T call(String service, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw new DownstreamException(service, "answered HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            // Connection refused, timeout, unreadable body: the service is not usable right now.
            throw new DownstreamException(service, e.getMessage(), e);
        }
    }
}
