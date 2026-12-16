package com.jobradar.agent.application.port;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * profile-service. Reads go to the user-facing API with the user's token. The two proposal endpoints are
 * internal ({@code /internal/profiles/{userId}/…}, service token); the user ID always comes from the
 * caller's verified token, never from the model's arguments, so a tool can only propose to its own user.
 */
public interface ProfileApi {

    /** {@code GET /profiles/me}. */
    JsonNode me();

    /** {@code POST /internal/profiles/{userId}/bullets/drafts {"bullets": [...]}} → the created drafts. */
    JsonNode addBulletDrafts(UUID userId, JsonNode body);

    /** {@code POST /internal/profiles/{userId}/suggestions {"items": [...]}} → the suggestions with their flags. */
    JsonNode suggest(UUID userId, JsonNode body);
}
