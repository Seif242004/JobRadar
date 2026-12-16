package com.jobradar.matching.api;

import com.jobradar.matching.application.SemanticSearch;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Semantic search over open postings (the agent's search tool uses it with the user's token). */
@RestController
class SearchController {

    static final int MAX_QUERY_CHARS = 500;
    static final int DEFAULT_LIMIT = 10;
    static final int MAX_LIMIT = 50;

    private final SemanticSearch search;

    SearchController(SemanticSearch search) {
        this.search = search;
    }

    @GetMapping("/search/semantic")
    SearchResponse semantic(CurrentUser user, @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit) {
        if (q == null || q.isBlank()) {
            throw ApiException.badRequest("invalid-query", "Invalid query", "q must not be blank");
        }
        if (q.length() > MAX_QUERY_CHARS) {
            throw ApiException.badRequest("invalid-query", "Invalid query", "q must be at most " + MAX_QUERY_CHARS + " characters");
        }
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(MAX_LIMIT, limit));
        var hits = search.search(user.id(), q, size).stream()
                .map(h -> new Hit(h.postingId(), h.title(), h.companyName(), Math.round(h.similarity() * 1000) / 1000.0))
                .toList();
        return new SearchResponse(hits);
    }

    record SearchResponse(List<Hit> items) {}

    record Hit(UUID postingId, String title, String companyName, double similarity) {}
}
