package com.jobradar.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** RFC 6749 section 5.2 error response of the token endpoint. */
public record OAuthErrorResponse(
        @JsonProperty("error") String error,
        @JsonProperty("error_description") String errorDescription) {}
