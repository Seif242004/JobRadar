package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.PostingQueryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service lookups (scope {@code internal}, enforced by the starter for /internal/**).
 * Matching reads postings, trust included, here after a {@code posting.ingested} event.
 */
@RestController
@RequestMapping("/internal/postings")
class InternalPostingController {

    record BatchRequest(@NotNull @Size(max = PostingQueryService.MAX_BATCH) List<UUID> ids) {}

    private final PostingQueryService queries;

    InternalPostingController(PostingQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/{id}")
    PostingResponse get(@PathVariable UUID id) {
        return PostingResponse.of(queries.get(id));
    }

    /** Unknown IDs are left out of {@code items}; the order follows {@code ids}. */
    @PostMapping("/batch")
    Map<String, List<PostingResponse>> batch(@Valid @RequestBody BatchRequest request) {
        return Map.of("items", queries.batch(request.ids()).stream().map(PostingResponse::of).toList());
    }
}
