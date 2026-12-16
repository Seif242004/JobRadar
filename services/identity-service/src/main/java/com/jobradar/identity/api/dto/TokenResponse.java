package com.jobradar.identity.api.dto;

import com.jobradar.identity.application.TokenPair;

/** Access token (JWT, Bearer) plus the opaque refresh token; {@code expiresIn} is in seconds. */
public record TokenResponse(String accessToken, String refreshToken, long expiresIn, String tokenType) {

    public static TokenResponse from(TokenPair pair) {
        return new TokenResponse(pair.accessToken(), pair.refreshToken(), pair.expiresInSeconds(), "Bearer");
    }

    @Override
    public String toString() {
        return "TokenResponse[expiresIn=" + expiresIn + "]";
    }
}
