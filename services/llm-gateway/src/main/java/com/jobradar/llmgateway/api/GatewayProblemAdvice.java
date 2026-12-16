package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.LlmGatewayException;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Runs before the starter's advice: adds the routing attempts to gateway problems, and turns a service
 * token sent to a user-only endpoint into a 401 instead of a 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayProblemAdvice {

    @ExceptionHandler(LlmGatewayException.class)
    ProblemDetail handleGateway(LlmGatewayException e) {
        return Problems.of(e);
    }

    @ExceptionHandler(InsufficientAuthenticationException.class)
    ProblemDetail handleNoUser(InsufficientAuthenticationException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
        problem.setType(URI.create(ApiException.TYPE_BASE + "unauthorized"));
        problem.setTitle("User token required");
        return problem;
    }
}
