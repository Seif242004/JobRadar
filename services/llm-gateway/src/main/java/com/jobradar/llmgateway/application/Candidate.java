package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ModelRef;
import com.jobradar.llmgateway.domain.ModelSpec;

/** A routable model: the reference as written, its provider and its catalog entry (both null if unknown). */
public record Candidate(ModelRef ref, RegisteredProvider provider, ModelSpec model) {

    public boolean known() {
        return provider != null && model != null;
    }

    /** The reference with the wire model id, for the ledger and metrics. */
    public ModelRef wireRef() {
        return known() ? model.ref() : ref;
    }
}
