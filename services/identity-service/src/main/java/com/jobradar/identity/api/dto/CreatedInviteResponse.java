package com.jobradar.identity.api.dto;

import com.jobradar.identity.domain.Invite;
import java.time.Instant;

public record CreatedInviteResponse(String code, Instant expiresAt, String email) {

    public static CreatedInviteResponse from(Invite invite) {
        return new CreatedInviteResponse(invite.code(), invite.expiresAt(), invite.email());
    }
}
