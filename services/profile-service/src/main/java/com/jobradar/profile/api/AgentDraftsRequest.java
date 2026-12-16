package com.jobradar.profile.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Bullets the agent drafted with the user in conversation. */
public record AgentDraftsRequest(@NotEmpty @Size(max = 100) List<@Valid BulletRequest> bullets) {}
