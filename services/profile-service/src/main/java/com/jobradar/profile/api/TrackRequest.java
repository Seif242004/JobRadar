package com.jobradar.profile.api;

import com.jobradar.profile.domain.TrackValues;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** A job track; {@code active} defaults to true. */
public record TrackRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 20) List<@NotBlank @Size(max = 100) String> roles,
        @Size(max = 50) List<@NotBlank @Size(max = 60) String> keywords,
        UUID baseCvId,
        Boolean active) {

    TrackValues toValues() {
        return new TrackValues(name, roles, keywords, baseCvId, active == null || active);
    }
}
