package com.jobradar.profile.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** An ordered selection of bullets; may be empty. */
public record BulletIdsRequest(@NotNull @Size(max = 200) List<@NotNull UUID> bulletIds) {}
