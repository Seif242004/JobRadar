package com.jobradar.profile.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** A list of IDs, for bulk actions (confirm drafts, reorder). */
public record IdsRequest(@NotEmpty @Size(max = 500) List<@NotNull UUID> ids) {}
