package com.jobradar.starter.web;

import java.net.URI;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Security exceptions thrown inside a controller (by {@code @PreAuthorize}, or by the
 * {@code CurrentUser} resolver when a request has no user) would otherwise reach the catch-all
 * handler in {@link ProblemDetailsAdvice} and become a 500. This advice runs first and maps them to
 * 401 and 403 problem details.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityProblemAdvice {

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleUnauthenticated(AuthenticationException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "Sign in to use this endpoint.");
        problem.setType(URI.create(ApiException.TYPE_BASE + "unauthenticated"));
        problem.setTitle("Unauthenticated");
        return problem;
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleForbidden(AccessDeniedException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                "You are not allowed to do this.");
        problem.setType(URI.create(ApiException.TYPE_BASE + "forbidden"));
        problem.setTitle("Forbidden");
        return problem;
    }
}
