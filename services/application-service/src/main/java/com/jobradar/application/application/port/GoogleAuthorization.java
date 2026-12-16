package com.jobradar.application.application.port;

import java.net.URI;

/** Google's OAuth 2.0 endpoints for the {@code gmail.send} grant (authorization code with PKCE). */
public interface GoogleAuthorization {

    String GMAIL_SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send";

    /** @param refreshToken never logged; {@code scope} is what the user actually granted */
    record Grant(String refreshToken, String scope) {}

    /** Client id, client secret and redirect URI are all set. */
    boolean configured();

    URI consentUrl(String state, String codeChallenge);

    /** Exchanges the authorization code; the verifier proves this service started the flow. */
    Grant exchange(String code, String codeVerifier);

    /** Best effort: a failure is logged, never thrown, because unlinking must always succeed locally. */
    void revoke(String refreshToken);
}
