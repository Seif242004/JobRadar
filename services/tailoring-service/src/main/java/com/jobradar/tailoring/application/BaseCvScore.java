package com.jobradar.tailoring.application;

import java.util.List;
import java.util.UUID;

/** How one of the user's base CVs, unchanged, covers a posting. */
public record BaseCvScore(UUID baseCvId, String name, double score, List<String> matchedKeywords,
        List<String> missingKeywords) {

    public BaseCvScore {
        matchedKeywords = List.copyOf(matchedKeywords);
        missingKeywords = List.copyOf(missingKeywords);
    }
}
