package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.starter.web.ApiException;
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
 * Problem types for a pasted link that could not be read; ordered before the starter's catch-all.
 * Security exceptions thrown inside a controller ({@code @PreAuthorize}, a service token where a user
 * is needed) are rethrown so Spring Security answers 401/403: the starter's catch-all would
 * otherwise turn them into 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class IngestionExceptionHandler {

    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void security(RuntimeException e) {
        throw e;
    }

    @ExceptionHandler(PageReadException.class)
    ProblemDetail pageRead(PageReadException e) {
        record Problem(HttpStatus status, String slug, String title) {}
        Problem problem = switch (e.reason()) {
            case BLOCKED_HOST -> new Problem(HttpStatus.UNPROCESSABLE_CONTENT, "host-not-fetched", "Link not readable");
            case ROBOTS_DISALLOWED -> new Problem(HttpStatus.UNPROCESSABLE_CONTENT, "robots-disallowed", "Link not readable");
            case UNREACHABLE -> new Problem(HttpStatus.BAD_GATEWAY, "source-unreachable", "Page unreachable");
            case UNREADABLE -> new Problem(HttpStatus.UNPROCESSABLE_CONTENT, "posting-unreadable", "No posting found");
        };
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(problem.status(), e.getMessage());
        detail.setType(URI.create(ApiException.TYPE_BASE + problem.slug()));
        detail.setTitle(problem.title());
        return detail;
    }
}
