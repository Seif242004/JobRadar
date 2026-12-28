package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.TokenResponse;
import com.jobradar.identity.application.AuthService;
import com.jobradar.starter.web.SessionRenewal;
import org.springframework.stereotype.Component;

/** {@code POST /auth/refresh} for the answer the web app opens with, when every service runs in one JVM. */
@Component
class OpeningSession implements SessionRenewal {

    private final AuthService auth;

    OpeningSession(AuthService auth) {
        this.auth = auth;
    }

    @Override
    public Renewed renew(String refreshToken) {
        var session = auth.renew(refreshToken);
        return new Renewed(session.userId(), TokenResponse.from(session.tokens()));
    }
}
