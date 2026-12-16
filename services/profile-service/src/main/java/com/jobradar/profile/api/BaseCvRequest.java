package com.jobradar.profile.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record BaseCvRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 200) List<@NotNull UUID> bulletIds) {}
