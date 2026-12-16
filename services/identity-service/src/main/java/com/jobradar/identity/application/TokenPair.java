package com.jobradar.identity.application;

/** What a successful login, registration or refresh hands back. */
public record TokenPair(String accessToken, String refreshToken, long expiresInSeconds) {

    @Override
    public String toString() {
        return "TokenPair[expiresIn=" + expiresInSeconds + "]";
    }
}
