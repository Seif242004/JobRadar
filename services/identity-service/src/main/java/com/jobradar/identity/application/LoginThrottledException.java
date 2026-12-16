package com.jobradar.identity.application;

import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import org.springframework.http.HttpStatus;

/** Too many failed logins for an address or an IP; rendered as 429 with {@code Retry-After}. */
public class LoginThrottledException extends ApiException {

    private final Duration retryAfter;

    public LoginThrottledException(Duration retryAfter) {
        super(HttpStatus.TOO_MANY_REQUESTS, "too-many-login-attempts", "Too many login attempts",
                "Too many failed logins. Try again in " + Math.max(1, retryAfter.toMinutes()) + " minute(s).");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
