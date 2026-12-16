package com.jobradar.matching.api;

import static com.jobradar.matching.Fixtures.NOW;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.MatchExplanation;
import com.jobradar.matching.application.MatchExplanation.BulletRef;
import com.jobradar.matching.application.MatchRecord;
import com.jobradar.matching.application.MatchView;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.domain.BlendWeights;
import com.jobradar.matching.domain.PostingSnapshot;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ApiFixtures {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final UUID BULLET = UUID.fromString("0193e0a0-0000-7000-8000-0000000000b1");

    private ApiFixtures() {}

    /** A hot match whose LLM was out of budget: the explanation says so and the weights were renormalised. */
    static MatchView hotMatch() {
        PostingSnapshot posting = Fixtures.internship(Duration.ofMinutes(90));
        var explanation = new MatchExplanation("In Egypt, internship", new BlendWeights(0.6667, 0.3333, 0),
                new BlendWeights(0.4, 0.2, 0.4), List.of("llm:budget-exhausted"), List.of(new BulletRef(BULLET, 0.66)),
                "Embedding match with 5 profile bullets");
        var record = new MatchRecord(USER, posting.id(), true, null, 90.0, 70.0, null, null, 83.33,
                Map.of("embeddingFit", 0.9, "rankerScore", 0.7), explanation, null, List.of(BULLET), 6.12, "HOT", NOW,
                "ranker=lgbm-3;llm=none", "SAVED");
        return new MatchView(new StoredMatch(record, posting), Band.HOT, 72.123, 90,
                List.of(new MatchView.BulletView(BULLET, "Built a Spring Boot API", 0.66)));
    }
}
