package com.jobradar.tailoring.domain.profile;

import java.util.List;
import java.util.UUID;

/** A kind of role the user targets, with the base CV that suits it. */
public record Track(UUID id, String name, List<String> roles, List<String> keywords, UUID baseCvId, boolean active) {

    public Track {
        roles = roles == null ? List.of() : List.copyOf(roles);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
    }
}
