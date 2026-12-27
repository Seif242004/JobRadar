package com.jobradar.ingestion.api;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.ManualPostingRequest;
import com.jobradar.ingestion.application.ManualPostingResult;
import com.jobradar.ingestion.application.ManualPostingService;
import com.jobradar.ingestion.application.PostingFilter;
import com.jobradar.ingestion.application.PostingQueryService;
import com.jobradar.ingestion.domain.Level;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.CacheControl;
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

/** The job catalog for signed-in users. */
@RestController
@RequestMapping("/postings")
class PostingController {

    private final PostingQueryService queries;
    private final ManualPostingService manual;

    PostingController(PostingQueryService queries, ManualPostingService manual) {
        this.queries = queries;
        this.manual = manual;
    }

    /**
     * Newest first ({@code first_seen_at desc}). {@code q} uses web-search syntax: words,
     * "quoted phrases" and -excluded words, over title, company, location and description.
     */
    @GetMapping
    CursorPage<PostingSummary> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String remotePolicy,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String postedAfter,
            @RequestParam(required = false) Double minTrust,
            @RequestParam(defaultValue = "false") boolean includeClosed,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        PostingFilter filter = new PostingFilter(q, source, Params.enumValue("remotePolicy", remotePolicy, RemotePolicy.class),
                Params.enumValue("level", level, Level.class), Params.instant("postedAfter", postedAfter), minTrust,
                includeClosed);
        CursorPage<Posting> page = queries.search(filter, cursor, limit);
        return CursorPage.of(page.items().stream().map(PostingSummary::of).toList(), page.nextCursor());
    }

    @GetMapping("/{id}")
    ResponseEntity<PostingResponse> get(@PathVariable UUID id) {
        // The browser keeps it as long as the server does: going back to a job asks nothing.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(PostingQueryService.PAGE_KEEP).cachePrivate())
                .body(PostingResponse.of(queries.page(id)));
    }

    /**
     * Adds a posting from a link or pasted text. 201 when it is new, 200 when it was already in the
     * catalog. With {@code Idempotency-Key}, a replay within 24 hours returns the first answer.
     */
    @PostMapping("/manual")
    ResponseEntity<PostingResponse> addManual(CurrentUser user,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ManualPostingBody body) {
        ManualPostingResult result = manual.submit(user.id(), idempotencyKey,
                new ManualPostingRequest(body.url(), body.text(), body.companyName(), body.title(), body.applyUrl()));
        PostingResponse response = PostingResponse.of(result.posting());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(URI.create("/postings/" + response.id()))
                .body(response);
    }
}
