package com.jobradar.application.api;

import com.jobradar.application.application.IdempotencyService;
import com.jobradar.starter.web.ApiException;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP half of {@code Idempotency-Key}: serializes the first response so a replay within the TTL
 * returns the very same status and body, byte for byte, without running the action again.
 */
@Component
class IdempotentResponses {

    static final String HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final IdempotencyService idempotency;
    private final JsonMapper json;

    IdempotentResponses(IdempotencyService idempotency, JsonMapper json) {
        this.idempotency = idempotency;
        this.json = json;
    }

    /**
     * @param fingerprint the method, path and body the key is bound to; the same key on another request is a 409
     */
    ResponseEntity<?> run(UUID userId, String key, String fingerprint, Supplier<ResponseEntity<?>> action) {
        if (key == null) {
            return action.get();
        }
        if (key.isBlank() || key.length() > ApiLimits.IDEMPOTENCY_KEY) {
            throw ApiException.badRequest("invalid-idempotency-key", "Invalid Idempotency-Key",
                    "the Idempotency-Key header must be 1 to " + ApiLimits.IDEMPOTENCY_KEY + " characters");
        }
        boolean[] ran = {false};
        IdempotencyService.Response response = idempotency.once(userId, key.strip(), fingerprint, () -> {
            ran[0] = true;
            ResponseEntity<?> first = action.get();
            return new IdempotencyService.Response(first.getStatusCode().value(), json.writeValueAsString(first.getBody()));
        });
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON);
        if (!ran[0]) {
            builder.header(REPLAYED_HEADER, "true");
        }
        return builder.body(response.body());
    }
}
