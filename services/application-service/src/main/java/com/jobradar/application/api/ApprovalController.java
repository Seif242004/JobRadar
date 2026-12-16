package com.jobradar.application.api;

import com.jobradar.application.application.ApprovalService;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The only way anything is sent: the user's own approval (guardrail 3). EMAIL applications are sent from
 * the user's linked account right away; every other channel is approved and answered with the apply link.
 */
@RestController
@RequestMapping("/applications")
@Tag(name = "Approvals", description = "Approve proposals; approval of an email application sends it")
class ApprovalController {

    private final ApprovalService approvals;
    private final IdempotentResponses idempotent;

    ApprovalController(ApprovalService approvals, IdempotentResponses idempotent) {
        this.approvals = approvals;
        this.idempotent = idempotent;
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve one application (409 daily-cap-reached when today's cap is used up)")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ApprovalResponse.class)))
    ResponseEntity<?> approve(CurrentUser user, @PathVariable UUID id,
            @RequestHeader(name = IdempotentResponses.HEADER, required = false) String key) {
        return idempotent.run(user.id(), key, "POST /applications/" + id + "/approve",
                () -> ResponseEntity.ok(ApprovalResponse.of(approvals.approve(user.id(), id))));
    }

    @PostMapping({"/approve", "/approve-batch"})
    @Operation(summary = "Approve the ticked review-queue items in order, with one result per item")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = BulkApprovalResponse.class)))
    ResponseEntity<?> approveAll(CurrentUser user, @Valid @RequestBody BulkApproveRequest request,
            @RequestHeader(name = IdempotentResponses.HEADER, required = false) String key) {
        String fingerprint = "POST /applications/approve "
                + request.ids().stream().map(UUID::toString).collect(Collectors.joining(","));
        return idempotent.run(user.id(), key, fingerprint,
                () -> ResponseEntity.ok(BulkApprovalResponse.of(approvals.approveAll(user.id(), request.ids()))));
    }
}
