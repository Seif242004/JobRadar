package com.jobradar.agent.infra.http;

import com.jobradar.agent.application.port.ProfileApi;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * profile-service. Reading the profile is a user call ({@code /profiles/me}, user token). Drafts and
 * suggestions go to {@code /internal/**} with a service token; the user ID in that path is always the
 * verified caller from the tool context.
 */
public final class HttpProfileApi implements ProfileApi {

    private final ServiceHttp user;
    private final ServiceHttp internal;

    /**
     * @param userClient     forwards the user's token (the starter's interceptor)
     * @param internalClient always sends a service token with scope {@code internal}
     */
    public HttpProfileApi(RestClient userClient, RestClient internalClient, JsonMapper json) {
        this.user = new ServiceHttp("profile-service", userClient, json);
        this.internal = new ServiceHttp("profile-service", internalClient, json);
    }

    @Override
    public JsonNode me() {
        return user.get(u -> u.path("/profiles/me").build());
    }

    @Override
    public JsonNode addBulletDrafts(UUID userId, JsonNode body) {
        return internal.post(u -> u.path("/internal/profiles/{userId}/bullets/drafts").build(userId), body);
    }

    @Override
    public JsonNode suggest(UUID userId, JsonNode body) {
        return internal.post(u -> u.path("/internal/profiles/{userId}/suggestions").build(userId), body);
    }
}
