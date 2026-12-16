package com.jobradar.application.api;

import com.jobradar.application.application.DailyCapReachedException;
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
 * Problems specific to this service, ordered before the starter's catch-all: the daily cap carries the
 * numbers the UI shows, and the two database races a user can cause (two tabs editing one application,
 * the pipeline and the user proposing the same posting at once) become 409s instead of 500s.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApplicationProblemAdvice {

    @ExceptionHandler(DailyCapReachedException.class)
    ProblemDetail dailyCapReached(DailyCapReachedException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
        problem.setType(e.type());
        problem.setTitle(e.title());
        problem.setProperty("dailyCap", e.cap());
        problem.setProperty("approvedToday", e.used());
        problem.setProperty("capResetsAt", e.resetsAt());
        return problem;
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentUpdate(OptimisticLockingFailureException e) {
        return conflict("concurrent-update", "Changed by another request",
                "this application was changed at the same time by another request; reload and try again");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity(DataIntegrityViolationException e) {
        return conflict("application-exists", "Application exists",
                "you already have an application for this posting");
    }

    private static ProblemDetail conflict(String slug, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problem.setType(URI.create(ApiException.TYPE_BASE + slug));
        problem.setTitle(title);
        return problem;
    }
}
