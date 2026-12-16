package com.jobradar.profile.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record WatchlistRequest(
        @NotBlank @Size(max = 200) String companyName,
        @Size(max = 500) @Pattern(regexp = "^https?://\\S+$", message = "must be an http(s) URL") String careersUrl,
        @Size(max = 1000) String notes) {}
