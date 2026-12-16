package com.jobradar.tailoring.domain.profile;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A curated selection of bullets the user keeps for one kind of role ("Backend", "Graphics"). */
public record BaseCv(UUID id, String name, UUID trackId, List<UUID> bulletIds) {

    public BaseCv {
        Objects.requireNonNull(id, "id");
        name = name == null || name.isBlank() ? "Base CV" : name.strip();
        bulletIds = bulletIds == null ? List.of() : List.copyOf(bulletIds);
    }
}
