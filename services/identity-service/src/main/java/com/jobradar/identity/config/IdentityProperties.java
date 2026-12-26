package com.jobradar.identity.config;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of identity-service, under {@code jobradar.identity}. Secrets (key encryption secret,
 * bootstrap admin password, service client secrets) come from the environment and have no default.
 *
 * @param openRegistration   allow sign-up without an invite code (local demos only)
 * @param accessTokenTtl     lifetime of user access tokens
 * @param refreshTokenTtl    lifetime of each refresh token (sliding: every refresh issues a fresh one)
 * @param serviceTokenTtl    lifetime of client-credentials tokens
 * @param inviteTtl          default validity of a new invite
 * @param passwordHashStrength BCrypt cost factor (log2 rounds); accounts move to a new one at their next sign-in
 * @param keys               signing key encryption and rotation
 * @param loginThrottle      brute-force protection for {@code POST /auth/login}
 * @param bootstrapAdmin     the first administrator, created when the user table is empty
 * @param serviceClients     clients allowed to use the client-credentials grant
 * @param deletionReplay     re-announcing recent deletions so services that were down catch up
 * @param inviteCodes        shared codes anyone may sign up with, any number of times, besides the
 *                           one-time invites an administrator creates ({@code JOBRADAR_INVITE_CODES},
 *                           comma-separated); empty by default, so sign-up then needs a one-time invite
 */
@ConfigurationProperties("jobradar.identity")
public record IdentityProperties(
        boolean openRegistration,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration serviceTokenTtl,
        Duration inviteTtl,
        Integer passwordHashStrength,
        Keys keys,
        LoginThrottle loginThrottle,
        BootstrapAdmin bootstrapAdmin,
        List<ServiceClient> serviceClients,
        DeletionReplay deletionReplay,
        List<String> inviteCodes) {

    public IdentityProperties {
        accessTokenTtl = Objects.requireNonNullElse(accessTokenTtl, Duration.ofMinutes(15));
        refreshTokenTtl = Objects.requireNonNullElse(refreshTokenTtl, Duration.ofDays(30));
        serviceTokenTtl = Objects.requireNonNullElse(serviceTokenTtl, Duration.ofMinutes(10));
        inviteTtl = Objects.requireNonNullElse(inviteTtl, Duration.ofDays(7));
        passwordHashStrength = Objects.requireNonNullElse(passwordHashStrength, 10);
        keys = Objects.requireNonNullElse(keys, new Keys(null, null, null, null));
        loginThrottle = Objects.requireNonNullElse(loginThrottle, new LoginThrottle(null, null, null, null));
        bootstrapAdmin = Objects.requireNonNullElse(bootstrapAdmin, new BootstrapAdmin(null, null, null));
        serviceClients = serviceClients == null ? List.of() : List.copyOf(serviceClients);
        deletionReplay = Objects.requireNonNullElse(deletionReplay, new DeletionReplay(true, null));
        inviteCodes = inviteCodes == null ? List.of()
                : inviteCodes.stream().map(String::strip).filter(c -> !c.isEmpty()).toList();
    }

    /**
     * @param encryptionSecret secret the private-key encryption key is derived from
     *                         ({@code JOBRADAR_KEY_ENCRYPTION_SECRET}); when blank an ephemeral key is
     *                         generated per boot, which is only acceptable on a laptop
     * @param rotationPeriod   how long a key signs before it is replaced
     * @param retiredKeyGrace  how long a retired key stays in the JWKS
     * @param ownsStoredKeys   whether this process creates, replaces and rotates the stored keys. A
     *                         process that shares the database with the real deployment but is not
     *                         it (the free deploy's refresh job, a CI start-up check) sets false: it
     *                         leaves the stored keys alone and, when it cannot decrypt the active one,
     *                         signs with a key held only in its own memory
     */
    public record Keys(String encryptionSecret, Duration rotationPeriod, Duration retiredKeyGrace,
            Boolean ownsStoredKeys) {
        public Keys {
            rotationPeriod = Objects.requireNonNullElse(rotationPeriod, Duration.ofDays(30));
            retiredKeyGrace = Objects.requireNonNullElse(retiredKeyGrace, Duration.ofDays(30));
            ownsStoredKeys = Objects.requireNonNullElse(ownsStoredKeys, Boolean.TRUE);
        }

        public boolean hasEncryptionSecret() {
            return encryptionSecret != null && !encryptionSecret.isBlank();
        }
    }

    /**
     * @param maxFailuresPerEmail failed logins for one address within {@code window} before it locks
     * @param maxFailuresPerIp    failed logins from one IP within {@code window} before it locks
     * @param window              how far back failures are counted
     * @param lockout             how long a locked address or IP must wait
     */
    public record LoginThrottle(Integer maxFailuresPerEmail, Integer maxFailuresPerIp, Duration window,
            Duration lockout) {
        public LoginThrottle {
            maxFailuresPerEmail = Objects.requireNonNullElse(maxFailuresPerEmail, 5);
            maxFailuresPerIp = Objects.requireNonNullElse(maxFailuresPerIp, 50);
            window = Objects.requireNonNullElse(window, Duration.ofMinutes(15));
            lockout = Objects.requireNonNullElse(lockout, Duration.ofMinutes(15));
        }
    }

    /**
     * The administrator ({@code JOBRADAR_ADMIN_EMAIL}, {@code JOBRADAR_ADMIN_PASSWORD}). With both set the
     * account is created on an empty database; with the email set, an existing account with that address
     * is made an administrator at startup.
     */
    public record BootstrapAdmin(String email, String password, String displayName) {
        public BootstrapAdmin {
            displayName = displayName == null || displayName.isBlank() ? "Administrator" : displayName;
        }

        public boolean configured() {
            return hasEmail() && password != null && !password.isBlank();
        }

        public boolean hasEmail() {
            return email != null && !email.isBlank();
        }
    }

    /**
     * A service allowed to request client-credentials tokens. Give either the plain {@code secret}
     * (from the environment; kept in memory as a digest) or a BCrypt {@code secretHash}.
     */
    public record ServiceClient(String id, String secret, String secretHash, List<String> scopes) {
        public ServiceClient {
            scopes = scopes == null || scopes.isEmpty() ? List.of("internal") : List.copyOf(scopes);
        }

        public boolean hasCredential() {
            return (secret != null && !secret.isBlank()) || (secretHash != null && !secretHash.isBlank());
        }
    }

    /**
     * @param enabled run the nightly replay
     * @param window  deletions younger than this are announced again
     */
    public record DeletionReplay(Boolean enabled, Duration window) {
        public DeletionReplay {
            enabled = Objects.requireNonNullElse(enabled, Boolean.TRUE);
            window = Objects.requireNonNullElse(window, Duration.ofDays(7));
        }
    }
}
