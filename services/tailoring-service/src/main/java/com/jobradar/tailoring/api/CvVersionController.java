package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import com.jobradar.tailoring.application.CvVersionQueries;
import com.jobradar.tailoring.application.OnDemandTailoring;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's tailored CVs. Every read and write is scoped to the JWT subject. */
@RestController
@RequestMapping("/cv-versions")
class CvVersionController {

    static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;

    private final OnDemandTailoring tailoring;
    private final CvVersionQueries queries;

    CvVersionController(OnDemandTailoring tailoring, CvVersionQueries queries) {
        this.tailoring = tailoring;
        this.queries = queries;
    }

    /**
     * Tailors a CV now: 201 with the READY version when the run finished within the timeout, 202 with
     * the PENDING version (poll {@code GET /cv-versions/{id}}) when it is still running, 200 when an
     * {@code Idempotency-Key} replays an earlier request.
     */
    @PostMapping
    @Operation(summary = "Tailor a one-page CV for a posting from your own bullets")
    ResponseEntity<CvVersionResponse> tailor(CurrentUser user,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TailorRequest request) {
        if (idempotencyKey != null && idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw ApiException.badRequest("invalid-idempotency-key", "Invalid Idempotency-Key",
                    "the Idempotency-Key may have at most " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        OnDemandTailoring.Result result = tailoring.tailor(user.id(), idempotencyKey, request.postingId(),
                request.baseCvId());
        HttpStatus status = result.replayed() ? HttpStatus.OK
                : result.completed() ? HttpStatus.CREATED : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .location(URI.create("/cv-versions/" + result.version().id()))
                .body(CvVersionResponse.of(result.version()));
    }

    @GetMapping
    @Operation(summary = "Your CV versions, newest first, optionally for one posting")
    CursorPage<CvVersionResponse> list(CurrentUser user, @RequestParam(required = false) UUID postingId,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        var page = queries.list(user.id(), postingId, cursor, CursorPage.limit(limit));
        return CursorPage.of(page.items().stream().map(CvVersionResponse::of).toList(), page.nextCursor());
    }

    @GetMapping("/{id}")
    CvVersionResponse get(CurrentUser user, @PathVariable UUID id) {
        return CvVersionResponse.of(queries.get(user.id(), id));
    }

    @GetMapping("/{id}/pdf")
    @Operation(summary = "The PDF of one of your CV versions")
    ResponseEntity<InputStreamResource> pdf(CurrentUser user, @PathVariable UUID id) {
        return PdfResponses.of(queries.pdf(user.id(), id));
    }

    /** @param baseCvId one of the caller's base CVs to start from; null lets tailoring choose */
    record TailorRequest(@NotNull(message = "is required") UUID postingId, UUID baseCvId) {}
}
