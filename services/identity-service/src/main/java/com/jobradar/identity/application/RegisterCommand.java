package com.jobradar.identity.application;

/** Input of a sign-up; {@code inviteCode} may be null only when open registration is on. */
public record RegisterCommand(String inviteCode, String email, String password, String displayName) {

    @Override
    public String toString() {
        return "RegisterCommand[displayName=" + displayName + "]";
    }
}
