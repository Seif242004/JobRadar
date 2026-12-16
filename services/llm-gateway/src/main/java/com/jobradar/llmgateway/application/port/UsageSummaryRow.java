package com.jobradar.llmgateway.application.port;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A user's successful calls aggregated by day (Africa/Cairo), provider and purpose. */
public record UsageSummaryRow(LocalDate day, String provider, String purpose, long calls, long inputTokens,
        long outputTokens, BigDecimal costUsd) {}
