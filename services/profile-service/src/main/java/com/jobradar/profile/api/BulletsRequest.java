package com.jobradar.profile.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The lines of a CV, added together. */
public record BulletsRequest(@NotEmpty @Size(max = 200) List<@NotNull @Valid BulletRequest> bullets) {}
