package com.jobradar.llmgateway.application;

import java.time.Duration;

/**
 * @param cacheEnabled      whether deterministic answers are cached
 * @param chatTtl           how long a cached chat answer lives (24 h by default)
 * @param embeddingTtl      how long a cached vector lives (30 days by default)
 * @param defaultMaxTokens  output tokens assumed for budget estimates when a request sets no cap
 */
public record ChatSettings(boolean cacheEnabled, Duration chatTtl, Duration embeddingTtl, int defaultMaxTokens) {}
