package com.jobradar.matching.api;

import com.jobradar.matching.api.MatchResponses.MatchDetail;
import com.jobradar.matching.application.MatchQueries;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service read of one match, including the feature vector; the ranker reads it to train.
 * The starter restricts {@code /internal/**} to client-credentials tokens with scope {@code internal}.
 */
@RestController
class InternalMatchController {

    private final MatchQueries queries;

    InternalMatchController(MatchQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/internal/matches/{userId}/{postingId}")
    MatchDetail detail(@PathVariable UUID userId, @PathVariable UUID postingId) {
        return MatchResponses.detail(queries.detail(userId, postingId), true);
    }
}
