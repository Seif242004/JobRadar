package com.jobradar.llmgateway.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * One candidate the router considered, returned to the caller so fallbacks are visible.
 *
 * @param reason why a candidate was skipped or failed (for example {@code circuit_open}, {@code http_503})
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Attempt(String provider, String model, Outcome outcome, String reason, long latencyMs) {

    public enum Outcome {
        OK, RATE_LIMITED, TIMEOUT, ERROR, REJECTED, SKIPPED;

        @JsonValue
        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static Attempt skipped(ModelRef ref, String reason) {
        return new Attempt(ref.provider(), ref.model(), Outcome.SKIPPED, reason, 0);
    }

    public boolean ranAtProvider() {
        return outcome != Outcome.SKIPPED;
    }
}
