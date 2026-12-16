package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.LlmGatewayException;
import com.jobradar.llmgateway.application.port.ProviderException;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/** Builds RFC 9457 problem details for routing failures, in responses and in stream error events. */
final class Problems {

    private Problems() {}

    static ProblemDetail of(Throwable error) {
        if (error instanceof ApiException api) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(api.status(), api.getMessage());
            problem.setType(api.type());
            problem.setTitle(api.title());
            if (api instanceof LlmGatewayException gateway && !gateway.attempts().isEmpty()) {
                problem.setProperty("attempts", gateway.attempts());
            }
            return problem;
        }
        if (error instanceof ProviderException provider) {
            // Only reachable mid-stream, after tokens were sent and fallback was no longer possible.
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, provider.getMessage());
            problem.setType(URI.create(ApiException.TYPE_BASE + "provider-error"));
            problem.setTitle("Provider error");
            return problem;
        }
        if (error instanceof IllegalArgumentException invalid) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, invalid.getMessage());
            problem.setType(URI.create(ApiException.TYPE_BASE + "invalid-request"));
            problem.setTitle("Invalid request");
            return problem;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Something went wrong on our side. The error has been logged.");
        problem.setType(URI.create(ApiException.TYPE_BASE + "internal-error"));
        problem.setTitle("Internal error");
        return problem;
    }
}
