package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.TailoringApi;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** tailoring-service, with the user's token. */
public final class HttpTailoringApi implements TailoringApi {

    private final ServiceHttp http;
    private final JsonMapper json;

    public HttpTailoringApi(RestClient client, JsonMapper json) {
        this.http = new ServiceHttp("tailoring-service", client, json);
        this.json = json;
    }

    @Override
    public JsonNode createCvVersion(UUID postingId, UUID baseCvId) {
        ObjectNode body = json.createObjectNode().put("postingId", postingId.toString());
        if (baseCvId != null) {
            body.put("baseCvId", baseCvId.toString());
        }
        return http.post(u -> u.path("/cv-versions").build(), body);
    }

    @Override
    public JsonNode compareBaseCvs(UUID postingId) {
        return http.get(u -> u.path("/ats/{postingId}").build(postingId));
    }
}
