package com.jobradar.llmgateway.domain;

import java.math.BigDecimal;

/** What has been spent today: globally, and by the calling user (zero for calls without a user). */
public record Spend(BigDecimal globalUsd, BigDecimal userUsd, long userCalls) {

    public static final Spend NONE = new Spend(BigDecimal.ZERO, BigDecimal.ZERO, 0);

    public Spend {
        globalUsd = globalUsd == null ? BigDecimal.ZERO : globalUsd;
        userUsd = userUsd == null ? BigDecimal.ZERO : userUsd;
    }

    public Spend plus(BigDecimal costUsd, boolean countsAsCall) {
        BigDecimal cost = costUsd == null ? BigDecimal.ZERO : costUsd;
        return new Spend(globalUsd.add(cost), userUsd.add(cost), userCalls + (countsAsCall ? 1 : 0));
    }
}
