package com.jobradar.matching.api;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.api.MatchResponses.FeedbackResponse;
import com.jobradar.matching.api.MatchResponses.MatchDetail;
import com.jobradar.matching.api.MatchResponses.MatchSummary;
import com.jobradar.matching.api.MatchResponses.Stats;
import com.jobradar.matching.application.FeedbackService;
import com.jobradar.matching.application.MatchQueries;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's matches. Every query is scoped to the JWT subject. */
@RestController
@RequestMapping("/matches")
class MatchController {

    private final MatchQueries queries;
    private final FeedbackService feedback;

    MatchController(MatchQueries queries, FeedbackService feedback) {
        this.queries = queries;
        this.feedback = feedback;
    }

    /** Matches by current priority, optionally of one band (HOT, WARM, BACKLOG, DEADLINE) and one track. */
    @GetMapping
    CursorPage<MatchSummary> list(CurrentUser user, @RequestParam(required = false) Band band,
            @RequestParam(required = false) UUID trackId, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        var page = queries.list(user.id(), band, trackId, cursor, CursorPage.limit(limit));
        return CursorPage.of(page.items().stream().map(MatchResponses::summary).toList(), page.nextCursor());
    }

    @GetMapping("/stats")
    Stats stats(CurrentUser user) {
        return MatchResponses.stats(queries.stats(user.id()));
    }

    /** One match with its explanation: the signals, the weights, the best bullets, the reason, the trust. */
    @GetMapping("/{postingId}")
    MatchDetail detail(CurrentUser user, @PathVariable UUID postingId) {
        return MatchResponses.detail(queries.detail(user.id(), postingId), false);
    }

    @PostMapping("/{postingId}/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    FeedbackResponse feedback(CurrentUser user, @PathVariable UUID postingId, @Valid @RequestBody FeedbackRequest request) {
        var receipt = feedback.record(user.id(), postingId, request.kind());
        return new FeedbackResponse(receipt.id(), receipt.postingId(), receipt.kind(), receipt.createdAt());
    }

    record FeedbackRequest(@NotNull(message = "must be APPLIED, SKIPPED, SAVED or HIDDEN") FeedbackKind kind) {}
}
