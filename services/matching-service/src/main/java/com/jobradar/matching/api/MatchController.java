package com.jobradar.matching.api;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.matching.api.MatchResponses.Facets;
import com.jobradar.matching.api.MatchResponses.FeedbackResponse;
import com.jobradar.matching.api.MatchResponses.MatchDetail;
import com.jobradar.matching.api.MatchResponses.MatchSummary;
import com.jobradar.matching.api.MatchResponses.Stats;
import com.jobradar.matching.application.FeedbackService;
import com.jobradar.matching.application.MatchQueries;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.matching.application.port.MatchSort;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.matching.domain.PostingFacets;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.ServletWebRequest;

/** The caller's matches. Every query is scoped to the JWT subject. */
@RestController
@RequestMapping("/matches")
class MatchController {

    private final MatchQueries queries;
    private final FeedbackService feedback;
    private final MatchCaching caching;
    private final Clock clock;

    MatchController(MatchQueries queries, FeedbackService feedback, MatchCaching caching, Clock clock) {
        this.queries = queries;
        this.feedback = feedback;
        this.caching = caching;
        this.clock = clock;
    }

    /**
     * Matches by current priority. Every filter is optional; lists are comma-separated alternatives
     * ({@code kind=INTERNSHIP,WORKING_STUDENT}) and different filters all apply.
     */
    @GetMapping
    ResponseEntity<CursorPage<MatchSummary>> list(CurrentUser user, ServletWebRequest request, @RequestParam(required = false) Band band,
            @RequestParam(required = false) FitLevel fit,
            @RequestParam(required = false) UUID trackId, @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> country, @RequestParam(required = false) List<String> remote,
            @RequestParam(defaultValue = "false") boolean remoteAnywhere,
            @RequestParam(required = false) List<String> kind, @RequestParam(required = false) List<String> seniority,
            @RequestParam(required = false) List<String> field, @RequestParam(required = false) String company,
            @RequestParam(required = false) Integer postedWithinDays,
            @RequestParam(defaultValue = "false") boolean students, @RequestParam(defaultValue = "false") boolean salary,
            @RequestParam(defaultValue = "false") boolean saved,
            @RequestParam(defaultValue = "false") boolean hidden, @RequestParam(required = false) MatchSort sort,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        if (postedWithinDays != null && (postedWithinDays < 1 || postedWithinDays > 365)) {
            throw ApiException.badRequest("invalid-filter", "Invalid filter", "postedWithinDays must be 1 to 365");
        }
        var filters = new MatchFilters(band, fit, trackId, limited(q, "q"), limited(country, "country"),
                allowed(remote, REMOTE, "remote"), remoteAnywhere, allowed(kind, PostingFacets.KINDS, "kind"),
                allowed(seniority, PostingFacets.SENIORITIES, "seniority"), allowed(field, PostingFacets.FIELDS, "field"),
                limited(company, "company"),
                postedWithinDays == null ? null : clock.instant().minus(Duration.ofDays(postedWithinDays)),
                students, salary, saved, hidden, sort);
        int size = CursorPage.limit(limit);
        return caching.unlessUnchanged(user.id(), request, () -> {
            var page = queries.list(user.id(), filters, cursor, size);
            return CursorPage.of(page.items().stream().map(MatchResponses::summary).toList(), page.nextCursor());
        });
    }

    /** How many of the caller's matches carry each filter value, so the filter chips can show counts. */
    @GetMapping("/facets")
    ResponseEntity<Facets> facets(CurrentUser user, ServletWebRequest request) {
        return caching.unlessUnchanged(user.id(), request, () -> MatchResponses.facets(queries.facets(user.id())));
    }

    private static final List<String> REMOTE = List.of("REMOTE", "HYBRID", "ONSITE", "UNKNOWN");

    private static List<String> allowed(List<String> values, List<String> allowed, String name) {
        if (values == null) {
            return List.of();
        }
        List<String> upper = values.stream().map(v -> v.strip().toUpperCase(Locale.ROOT)).filter(v -> !v.isEmpty()).toList();
        for (String v : upper) {
            if (!allowed.contains(v)) {
                throw ApiException.badRequest("invalid-filter", "Invalid filter",
                        name + " must be one of " + String.join(", ", allowed));
            }
        }
        return upper;
    }

    private static List<String> limited(List<String> values, String name) {
        if (values == null) {
            return List.of();
        }
        if (values.size() > 20) {
            throw ApiException.badRequest("invalid-filter", "Invalid filter", name + " takes at most 20 values");
        }
        return values.stream().map(String::strip).filter(v -> !v.isEmpty()).map(v -> limited(v, name)).toList();
    }

    private static String limited(String value, String name) {
        if (value != null && value.length() > 100) {
            throw ApiException.badRequest("invalid-filter", "Invalid filter", name + " is longer than 100 characters");
        }
        return value;
    }

    @GetMapping("/stats")
    ResponseEntity<Stats> stats(CurrentUser user, ServletWebRequest request) {
        return caching.unlessUnchanged(user.id(), request, () -> MatchResponses.stats(queries.stats(user.id())));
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

    /** Takes back the last action on a match, for example to unsave it. */
    @DeleteMapping("/{postingId}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clearFeedback(CurrentUser user, @PathVariable UUID postingId) {
        feedback.clear(user.id(), postingId);
    }

    record FeedbackRequest(@NotNull(message = "must be APPLIED, SKIPPED, SAVED or HIDDEN") FeedbackKind kind) {}
}
