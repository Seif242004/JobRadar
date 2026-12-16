package com.jobradar.identity.api.dto;

import com.jobradar.identity.domain.Invite;
import java.time.Instant;
import java.util.UUID;

public record InviteResponse(String code, String email, Invite.Status status, UUID createdBy, Instant createdAt,
        Instant expiresAt, Instant usedAt, UUID usedBy) {

    public static InviteResponse from(Invite invite, Instant now) {
        return new InviteResponse(invite.code(), invite.email(), invite.status(now), invite.createdBy(),
                invite.createdAt(), invite.expiresAt(), invite.usedAt(), invite.usedBy());
    }
}
