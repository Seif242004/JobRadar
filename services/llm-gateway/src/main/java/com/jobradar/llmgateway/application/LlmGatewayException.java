package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * A routing failure. Carries the attempts so the problem detail shows what was tried, which is what an
 * on-call engineer needs when every candidate failed.
 */
public class LlmGatewayException extends ApiException {

    private final transient List<Attempt> attempts;

    private LlmGatewayException(HttpStatus status, String slug, String title, String detail, List<Attempt> attempts) {
        super(status, slug, title, detail);
        this.attempts = List.copyOf(attempts);
    }

    public static LlmGatewayException budgetExhausted(List<Attempt> attempts) {
        return new LlmGatewayException(HttpStatus.TOO_MANY_REQUESTS, "budget-exhausted", "Budget exhausted",
                "Today's LLM budget is spent and no free model is available for this request", attempts);
    }

    /** No candidate could even be asked: no provider of this route has a key. Trying again does not help. */
    public static LlmGatewayException noModelSetUp(List<Attempt> attempts) {
        return new LlmGatewayException(HttpStatus.SERVICE_UNAVAILABLE, "no-model-set-up", "No AI model is set up",
                "No provider of this route has a key", attempts);
    }

    public static LlmGatewayException noProviderAvailable(List<Attempt> attempts) {
        return new LlmGatewayException(HttpStatus.SERVICE_UNAVAILABLE, "no-provider-available",
                "No provider available", "No configured model could serve this request right now", attempts);
    }

    public static LlmGatewayException invalidRequest(String detail, List<Attempt> attempts) {
        return new LlmGatewayException(HttpStatus.BAD_REQUEST, "invalid-request", "Invalid request", detail, attempts);
    }

    public static LlmGatewayException invalidRequest(String detail) {
        return invalidRequest(detail, List.of());
    }

    public List<Attempt> attempts() {
        return attempts;
    }
}
