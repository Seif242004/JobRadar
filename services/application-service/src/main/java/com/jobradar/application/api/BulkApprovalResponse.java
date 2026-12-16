package com.jobradar.application.api;

import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.application.view.ApprovalResult;
import com.jobradar.application.application.view.BulkApprovalView;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * {@code POST /applications/approve}: always 200 with one result per id, each carrying the status and
 * problem type it would have had on its own ({@code 409 daily-cap-reached} once the cap is hit), so the UI
 * can mark exactly which items were approved, sent, or are still waiting.
 */
record BulkApprovalResponse(List<Item> results, List<UUID> approved, boolean capReached, int dailyCap,
        long approvedToday, Instant capResetsAt) {

    record Item(UUID id, ApprovalOutcome outcome, int status, URI type, String detail, ApplicationView application) {}

    static BulkApprovalResponse of(BulkApprovalView view) {
        List<Item> items = view.results().stream()
                .map(r -> new Item(r.id(), r.outcome(), status(r).value(), r.problemType(), r.detail(), r.application()))
                .toList();
        return new BulkApprovalResponse(items, view.approved(), view.capReached(), view.dailyCap(),
                view.approvedToday(), view.capResetsAt());
    }

    static HttpStatus status(ApprovalResult result) {
        return switch (result.outcome()) {
            case APPROVED, SENT, UNCHANGED -> HttpStatus.OK;
            // The approval stands but the email is not (known to be) out.
            case SEND_FAILED -> HttpStatus.BAD_GATEWAY;
            case SEND_UNCERTAIN -> HttpStatus.ACCEPTED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CAP_REACHED, NOT_APPROVABLE -> HttpStatus.CONFLICT;
            case BLOCKED -> unavailable(result.problemType()) ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.CONFLICT;
        };
    }

    private static boolean unavailable(URI type) {
        String path = type == null ? "" : type.getPath();
        return path.endsWith("-not-configured") || path.endsWith("downstream-unavailable");
    }
}
