package com.jobradar.identity.api;

import com.jobradar.identity.application.LoginThrottledException;
import com.jobradar.identity.domain.InviteNotRedeemableException;
import com.jobradar.identity.domain.WeakPasswordException;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Identity-specific problem mappings, consulted before the starter's catch-all advice. Besides the
 * domain exceptions, it maps Spring Security's method-level denials: thrown inside the controller,
 * they would otherwise hit the catch-all {@code Exception} handler and come out as 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class IdentityExceptionHandler {

    @ExceptionHandler(LoginThrottledException.class)
    ResponseEntity<ProblemDetail> loginThrottled(LoginThrottledException e) {
        return ResponseEntity.status(e.status())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.retryAfter().toSeconds())))
                .body(problem(e.status(), "too-many-login-attempts", e.title(), e.getMessage()));
    }

    @ExceptionHandler(WeakPasswordException.class)
    ProblemDetail weakPassword(WeakPasswordException e) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "weak-password", "Password too weak",
                "The password does not meet the policy.");
        problem.setProperty("errors", e.violations());
        return problem;
    }

    @ExceptionHandler(InviteNotRedeemableException.class)
    ProblemDetail inviteNotRedeemable(InviteNotRedeemableException e) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "invalid-invite", "Invalid invite", e.getMessage());
        problem.setProperty("reason", e.reason().name().toLowerCase(Locale.ROOT).replace('_', '-'));
        return problem;
    }

    /** A unique constraint lost a race (two sign-ups with the same email at the same moment). */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict(DataIntegrityViolationException e) {
        return problem(HttpStatus.CONFLICT, "conflict", "Conflict",
                "The request conflicts with existing data; please retry.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail accessDenied(AccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Forbidden", "You are not allowed to do this.");
    }

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail unauthenticated(AuthenticationException e) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication required",
                "This endpoint needs a user access token.");
    }

    private static ProblemDetail problem(HttpStatus status, String slug, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(ApiException.TYPE_BASE + slug));
        problem.setTitle(title);
        return problem;
    }
}
