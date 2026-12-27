package com.jobradar.starter.web;

import java.util.UUID;

/**
 * Renews a session for the single answer the web app opens with (see {@link OpeningPart}), in deploys where all
 * services run in one JVM. Someone who comes back has only a refresh token left, so opening the app took two
 * requests in a row, and on a small server at a busy moment that meant queueing twice. It does exactly what the
 * identity service's own refresh does, and fails with the same {@link ApiException}s.
 */
@FunctionalInterface
public interface SessionRenewal {

    /**
     * @param userId whose session it is
     * @param tokens what the refresh endpoint answers, to be written by the identity service's JSON rules
     */
    record Renewed(UUID userId, Object tokens) {}

    Renewed renew(String refreshToken);
}
