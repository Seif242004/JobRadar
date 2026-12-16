package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.IngestionApi;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** ingestion-service's posting catalog, read with the user's token. */
public final class HttpIngestionApi implements IngestionApi {

    private final ServiceHttp http;

    public HttpIngestionApi(RestClient client, JsonMapper json) {
        this.http = new ServiceHttp("ingestion-service", client, json);
    }

    @Override
    public JsonNode posting(UUID postingId) {
        return http.get(u -> u.path("/postings/{id}").build(postingId));
    }
}
