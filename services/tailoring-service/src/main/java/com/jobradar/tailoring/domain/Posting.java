package com.jobradar.tailoring.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** The parts of an ingested posting that tailoring reads. */
public record Posting(UUID id, String title, String companyName, String location, String description,
        Instant closedAt) {

    public Posting {
        Objects.requireNonNull(id, "id");
        title = title == null ? "" : title;
        description = description == null ? "" : description;
    }

    public boolean closed() {
        return closedAt != null;
    }
}
