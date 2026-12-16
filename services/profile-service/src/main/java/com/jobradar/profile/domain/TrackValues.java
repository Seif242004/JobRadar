package com.jobradar.profile.domain;

import java.util.List;
import java.util.UUID;

/**
 * A job track: one kind of role the user pursues in parallel with others ("Backend", "ML engineer"),
 * each with its own keywords and base CV.
 */
public record TrackValues(String name, List<String> roles, List<String> keywords, UUID baseCvId, boolean active) {

    public TrackValues {
        name = Texts.blankToNull(name);
        if (name == null) {
            throw new IllegalArgumentException("track name must not be blank");
        }
        roles = Texts.cleanList(roles);
        keywords = Texts.cleanList(keywords);
    }
}
