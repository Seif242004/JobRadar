package com.jobradar.identity.api.dto;

import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UserResponse(UUID id, String email, String displayName, List<String> roles, Instant createdAt,
        Instant lastLoginAt) {

    public static UserResponse from(AppUser user) {
        return new UserResponse(user.id(), user.email(), user.displayName(),
                user.roles().stream().map(Role::name).toList(), user.createdAt(), user.lastLoginAt());
    }
}
