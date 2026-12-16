package com.jobradar.identity.api.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** JSON Merge Patch of the caller's account: absent or null fields stay unchanged. */
public record UpdateUserRequest(@Size(min = 1, max = 100) @Pattern(regexp = ".*\\S.*") String displayName) {}
