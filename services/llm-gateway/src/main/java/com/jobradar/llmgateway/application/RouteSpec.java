package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * What the router needs to know about a request to choose candidates.
 *
 * @param profile       a task profile or a pinned {@code provider/model}
 * @param userId        the user budgets and the ledger are charged to; null for background calls
 * @param purpose       free text for the ledger (rerank, tailor, agent …)
 * @param required      capabilities every candidate must have
 * @param estimatedCost worst-case cost of this request on a given model, for the budget check
 */
public record RouteSpec(String profile, UUID userId, String purpose, Set<Capability> required,
        Function<ModelSpec, BigDecimal> estimatedCost) {

    public RouteSpec {
        purpose = purpose == null || purpose.isBlank() ? "unspecified" : purpose.trim();
        required = Set.copyOf(required);
    }
}
