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

    /**
     * application-service records who proposed an application ({@code proposedBy}: USER or AGENT) from
     * this header; without it an agent's proposal would read as the user's own.
     */
    static final String PROPOSED_BY_HEADER = "X-JobRadar-Proposed-By";

    private final ServiceHttp http;

    public HttpApplicationApi(RestClient client, JsonMapper json) {
        this.http = new ServiceHttp("application-service", client, json);
    }

    @Override
    public JsonNode propose(JsonNode body) {
        return http.post(u -> u.path("/applications").build(), body, h -> h.set(PROPOSED_BY_HEADER, "agent"));
    }

    @Override
    public JsonNode stats() {
        return http.get(u -> u.path("/applications/stats").build());
    }
}
