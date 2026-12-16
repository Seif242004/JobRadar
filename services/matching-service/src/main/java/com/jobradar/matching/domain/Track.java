package com.jobradar.matching.domain;

import java.util.List;
import java.util.UUID;

/** A search track ("Backend", "AI"): the roles and keywords that make a posting belong to it. */
public record Track(UUID id, String name, List<String> roles, List<String> keywords) {

    public Track {
        roles = roles == null ? List.of() : List.copyOf(roles);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
    }
}
