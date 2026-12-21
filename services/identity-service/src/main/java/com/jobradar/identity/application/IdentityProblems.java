package com.jobradar.identity.application;

import com.jobradar.starter.web.ApiException;
import org.springframework.http.HttpStatus;

/** The identity-specific RFC 9457 problems, in one place so their slugs stay stable. */
public final class IdentityProblems {

    private IdentityProblems() {}

    /** Same answer for "no such user" and "wrong password", so the endpoint does not reveal accounts. */
    public static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "invalid-credentials", "Invalid credentials",
                "The email address or password is incorrect.");
    }

    public static ApiException invalidRefreshToken() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "invalid-refresh-token", "Invalid refresh token",
                "The refresh token is unknown, expired or revoked. Please log in again.");
    }

    public static ApiException emailTaken() {
        return ApiException.conflict("email-taken", "Email already registered",
                "An account with this email address already exists.");
    }

    public static ApiException inviteRequired() {
        return ApiException.badRequest("invite-required", "Invite required",
                "JobRadar is invite-only; registering needs an invite code.");
    }

    /** Changing the password needs the current one; a wrong one is a plain 400, not a 401, so the client keeps its session. */
    public static ApiException wrongPassword() {
        return ApiException.badRequest("wrong-password", "Wrong password", "The current password is incorrect.");
    }

    public static ApiException accountNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "account-not-found", "Account not found",
                "This account does not exist or has been deleted.");
    }

    /**
     * A rotated refresh token was presented again. Its own class so the refresh transaction can commit
     * the family revocation and still answer 401 ({@code noRollbackFor}).
     */
    public static final class RefreshTokenReusedException extends ApiException {
        public RefreshTokenReusedException() {
            super(HttpStatus.UNAUTHORIZED, "refresh-token-reused", "Refresh token reused",
                    "This refresh token was already used. For your safety every session started from the same "
                            + "login has been signed out; please log in again.");
        }
    }
}
