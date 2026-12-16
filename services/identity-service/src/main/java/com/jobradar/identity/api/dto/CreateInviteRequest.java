package com.jobradar.identity.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** Both fields optional: bind the invite to an address, and override the default validity. */
public record CreateInviteRequest(@Email @Size(max = 254) String email, @Min(1) @Max(90) Integer expiresInDays) {}
