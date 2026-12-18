package com.jobradar.matching.application;

import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.EmbeddingGateway.Embeddings;
import com.jobradar.matching.application.port.PostingStore;
import com.jobradar.matching.application.port.PostingStore.SimilarPosting;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Free-text search over open postings by meaning, for the web app and the agent's tools. */
@Service
public class SemanticSearch {

    private final EmbeddingService embeddings;
    private final PostingStore postings;

    public SemanticSearch(EmbeddingService embeddings, PostingStore postings) {
        this.embeddings = embeddings;
        this.postings = postings;
    }

    public List<SimilarPosting> search(UUID userId, String query, int limit) {
        Embeddings vector;
        try {
            vector = embeddings.embedQuery(query.strip(), userId);
        } catch (DownstreamException e) {
            // Unlike scoring, search has no fallback signal: say so instead of returning nothing.
            if (DownstreamException.BUDGET_EXHAUSTED.equals(e.reason())) {
                throw ApiException.unavailable("budget-exhausted", "LLM budget exhausted",
                        "Semantic search needs an embedding and your LLM budget is spent; try again later.");
            }
            throw ApiException.unavailable("search-unavailable", "Semantic search unavailable",
                    "The embedding service is unavailable; try again later.");
        }
        return postings.nearestOpen(vector.vectors().getFirst(), vector.model(), limit);
    }
}
