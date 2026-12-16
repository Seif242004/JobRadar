package com.jobradar.matching.application;

import java.util.List;

/**
 * @param reuseLlmVerdict    keep a previous LLM verdict instead of asking again; true when only
 *                           preferences changed, because the verdict depends on the posting and the bullets
 * @param upstreamDegraded   failures the caller already met (for example embedding while indexing)
 */
public record ScoreOptions(boolean reuseLlmVerdict, List<String> upstreamDegraded) {

    public static final ScoreOptions FRESH = new ScoreOptions(false, List.of());

    public ScoreOptions {
        upstreamDegraded = upstreamDegraded == null ? List.of() : List.copyOf(upstreamDegraded);
    }
}
