package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.ApplicationApi;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * application-service, with the user's token: creating a PROPOSED application and reading stats. The
 * approve and send endpoints are deliberately not mapped here.
 */
public final class HttpApplicationApi implements ApplicationApi {

    private final ServiceHttp http;

    public HttpApplicationApi(RestClient client, JsonMapper json) {
        this.http = new ServiceHttp("application-service", client, json);
    }

    @Override
    public JsonNode propose(JsonNode body) {
        return http.post(u -> u.path("/applications").build(), body);
    }

    @Override
    public JsonNode stats() {
        return http.get(u -> u.path("/applications/stats").build());
    }
}
