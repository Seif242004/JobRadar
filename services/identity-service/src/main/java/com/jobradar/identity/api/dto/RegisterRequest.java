package com.jobradar.identity.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code inviteCode} may be omitted only when open registration is enabled. */
public record RegisterRequest(
        @Size(max = 64) String inviteCode,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 200) String password,
        @NotBlank @Size(max = 100) String displayName) {

    @Override
    public String toString() {
        return "RegisterRequest[displayName=" + displayName + "]";
    }
}
