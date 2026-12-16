package com.jobradar.profile.api;

import com.jobradar.starter.web.ApiException;
import java.net.URI;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns the two database races a user can actually cause into 409s instead of 500s: editing the same
 * row in two tabs (optimistic locking) and creating the same unique thing twice at once (a unique
 * constraint behind a check that passed in both requests). Ordered before the starter's catch-all.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PersistenceProblemAdvice {

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentUpdate(OptimisticLockingFailureException e) {
        return problem("concurrent-update", "Changed by another request",
                "this item was changed at the same time by another request; reload and try again");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity(DataIntegrityViolationException e) {
        return problem("conflict", "Conflicting change",
                "the change conflicts with existing data (for example a duplicate name)");
    }

    private static ProblemDetail problem(String slug, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problem.setType(URI.create(ApiException.TYPE_BASE + slug));
        problem.setTitle(title);
        return problem;
    }
}
