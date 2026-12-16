package com.jobradar.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** RFC 6749 section 5.1 access token response; snake_case is mandated by the RFC. */
public record ServiceTokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in") long expiresIn,
        @JsonProperty("scope") String scope) {

    @Override
    public String toString() {
        return "ServiceTokenResponse[expiresIn=" + expiresIn + ", scope=" + scope + "]";
    }
}
