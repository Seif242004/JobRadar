package com.jobradar.ingestion.infra.http;

import com.jobradar.ingestion.application.port.SourceFetchException;
import java.net.URI;
import java.util.Map;

/**
 * The one way connectors and the page reader reach the network. Production uses
 * {@link JdkHttpFetcher}; tests pass a fake that serves recorded fixtures, so no test goes online.
 */
@FunctionalInterface
public interface HttpFetcher {

    /**
     * Sends one GET request and returns whatever the server answered, including error statuses.
     *
     * @throws SourceFetchException when no answer arrived (DNS, TLS, timeout)
     */
    FetchResponse get(URI uri, Map<String, String> headers);

    default FetchResponse get(URI uri) {
        return get(uri, Map.of());
    }
}
