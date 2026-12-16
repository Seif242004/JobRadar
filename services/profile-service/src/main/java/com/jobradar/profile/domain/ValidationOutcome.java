package com.jobradar.profile.domain;

import java.util.List;
import java.util.Set;

/**
 * What the no-invention validator found in a proposed text.
 *
 * @param flags   the kinds of problems
 * @param details one human-readable line per flag, for example "NEW_SKILL: Kubernetes"
 */
public record ValidationOutcome(Set<SuggestionFlag> flags, List<String> details) {

    public ValidationOutcome {
        flags = Set.copyOf(flags);
        details = List.copyOf(details);
    }

    public boolean clean() {
        return flags.isEmpty();
    }
}
