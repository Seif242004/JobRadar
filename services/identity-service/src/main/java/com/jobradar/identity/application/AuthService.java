package com.jobradar.identity.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.identity.application.port.InviteRepository;
import com.jobradar.identity.application.port.RefreshTokenRepository;
import com.jobradar.identity.application.port.UserRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.EmailAddress;
import com.jobradar.identity.domain.Invite;
import com.jobradar.identity.domain.InviteCode;
import com.jobradar.identity.domain.InviteNotRedeemableException;
import com.jobradar.identity.domain.PasswordPolicy;
import com.jobradar.identity.domain.RefreshToken;
import com.jobradar.identity.domain.Role;
import com.jobradar.identity.domain.TokenHash;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-up, login, refresh and logout. Access tokens are short-lived JWTs; refresh tokens are opaque
 * random strings whose hashes live in {@code refresh_token}, grouped into families (one per login).
 *
 * <p>Checking or hashing a password takes seconds on a small host, so sign-up and login do it between two
 * short transactions, never inside one: a few people signing in at once used to hold every database
 * connection of this service for the whole time, and everyone else's requests timed out.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final UserRepository users;
    private final InviteRepository invites;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenIssuer accessTokens;
    private final LoginAttemptGuard loginGuard;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final TransactionTemplate tx;
    /**
     * One password check per processor at a time, in turn. Side by side they would only slow each other down,
     * and the first person in the queue would wait as long as the last.
     */
    private final Semaphore hashing = new Semaphore(Runtime.getRuntime().availableProcessors(), true);
    private final boolean openRegistration;
    private final List<byte[]> sharedInviteCodes;
    private final Duration refreshTokenTtl;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, InviteRepository invites, RefreshTokenRepository refreshTokens,
            PasswordEncoder passwordEncoder, AccessTokenIssuer accessTokens, LoginAttemptGuard loginGuard,
            ApplicationEventPublisher events, Clock clock, TransactionTemplate tx, IdentityProperties properties) {
        this.users = users;
        this.invites = invites;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.loginGuard = loginGuard;
        this.events = events;
        this.clock = clock;
        this.tx = tx;
        this.openRegistration = properties.openRegistration();
        this.sharedInviteCodes = properties.inviteCodes().stream().map(AuthService::codeBytes).toList();
        this.refreshTokenTtl = properties.refreshTokenTtl();
    }

    /**
     * Creates an account from an invite, a shared invite code from the configuration, or without one
     * when open registration is on; publishes {@code user.registered} through the outbox in the same
     * transaction, and logs the user in.
     */
    public TokenPair register(RegisterCommand command) {
        String email = EmailAddress.normalize(command.email());
        PasswordPolicy.check(command.password(), email);
        // Refuse before the costly hash, and check again when saving: the invite may be used meanwhile.
        tx.executeWithoutResult(status -> redeemableInvite(command, email, clock.instant()));
        String passwordHash = inTurn(() -> passwordEncoder.encode(command.password()));
        return tx.execute(status -> createAccount(command, email, passwordHash));
    }

    private Optional<Invite> redeemableInvite(RegisterCommand command, String email, Instant now) {
        boolean shared = isSharedCode(command.inviteCode());
        Optional<Invite> invite = shared ? Optional.empty() : findInvite(command.inviteCode());
        if (invite.isEmpty() && !shared && !openRegistration) {
            throw IdentityProblems.inviteRequired();
        }
        invite.ifPresent(i -> i.ensureRedeemableBy(email, now));
        if (users.existsByEmail(email)) {
            throw IdentityProblems.emailTaken();
        }
        return invite;
    }

    private TokenPair createAccount(RegisterCommand command, String email, String passwordHash) {
        Instant now = clock.instant();
        Optional<Invite> invite = redeemableInvite(command, email, now);
        AppUser user = users.save(AppUser.register(UuidV7.next(clock), email, passwordHash, command.displayName(),
                Set.of(Role.USER), now));
        invite.ifPresent(i -> {
            i.redeem(user.id(), now);
            invites.save(i);
        });
        events.publishEvent(new UserRegistered(user.id(), user.email(), user.displayName()));
        log.info("user registered id={} email={} invite={}", user.id(), EmailAddress.mask(email),
                isSharedCode(command.inviteCode()) ? "shared" : invite.isPresent());
        return startSession(user, now);
    }

    /** Checks the password and starts a new session (a new refresh-token family). */
    public TokenPair login(String rawEmail, String password, String clientIp) {
        String email = EmailAddress.normalize(rawEmail);
        loginGuard.ensureAllowed(email, clientIp);

        Optional<AppUser> candidate = tx.execute(status -> users.findByEmail(email).filter(AppUser::isActive));
        boolean passwordMatches = candidate
                .map(user -> passwordMatches(password, user.passwordHash()))
                .orElseGet(() -> {
                    // An unknown email costs one BCrypt round too, so the time tells nothing about it.
                    inTurn(() -> passwordEncoder.encode("not-a-real-password"));
                    return false;
                });
        if (!passwordMatches) {
            loginGuard.recordFailure(email, clientIp);
            throw IdentityProblems.invalidCredentials();
        }
        loginGuard.recordSuccess(email);

        UUID userId = candidate.orElseThrow().id();
        String checkedHash = candidate.orElseThrow().passwordHash();
        // Hashed at another cost than today's: this is the one moment the password is here to hash it again.
        String newHash = passwordEncoder.upgradeEncoding(checkedHash)
                ? inTurn(() -> passwordEncoder.encode(password)) : null;
        return tx.execute(status -> {
            // Read again: the account may have been deleted while the password was checked.
            AppUser user = users.findById(userId).filter(AppUser::isActive)
                    .orElseThrow(IdentityProblems::invalidCredentials);
            Instant now = clock.instant();
            if (newHash != null) {
                user.rehashPassword(checkedHash, newHash);
            }
            user.recordLogin(now);
            users.save(user);
            return startSession(user, now);
        });
    }

    /**
     * Changes the password of a signed-in user. The current password is checked under the same
     * brute-force guard as login. Every existing session is signed out, and the caller gets a fresh one
     * so the device that made the change stays signed in.
     */
    @Transactional
    public TokenPair changePassword(UUID userId, String currentPassword, String newPassword) {
        AppUser user = users.findById(userId).filter(AppUser::isActive).orElseThrow(IdentityProblems::accountNotFound);
        loginGuard.ensureAllowed(user.email(), null);
        if (!passwordMatches(currentPassword, user.passwordHash())) {
            loginGuard.recordFailure(user.email(), null);
            throw IdentityProblems.wrongPassword();
        }
        loginGuard.recordSuccess(user.email());
        PasswordPolicy.check(newPassword, user.email());

        Instant now = clock.instant();
        user.changePassword(inTurn(() -> passwordEncoder.encode(newPassword)));
        users.save(user);
        int revoked = refreshTokens.revokeAllForUser(userId, now);
        log.info("password changed user={} sessionsRevoked={}", userId, revoked);
        return startSession(user, now);
    }

    /**
     * Signs the account out everywhere and starts a fresh session for the device that asked. The others lose
     * their session at their next refresh, so within the access token's few minutes.
     */
    @Transactional
    public TokenPair signOutOthers(UUID userId) {
        AppUser user = users.findById(userId).filter(AppUser::isActive).orElseThrow(IdentityProblems::accountNotFound);
        Instant now = clock.instant();
        int revoked = refreshTokens.revokeAllForUser(userId, now);
        log.info("signed out everywhere else user={} sessionsRevoked={}", userId, revoked);
        return startSession(user, now);
    }

    /**
     * Exchanges a refresh token for a new pair (rotation). Presenting a token that was already rotated
     * revokes the whole family and fails with {@code refresh-token-reused}; that revocation must be
     * committed even though the call fails, hence {@code noRollbackFor}.
     */
    @Transactional(noRollbackFor = IdentityProblems.RefreshTokenReusedException.class)
    public TokenPair refresh(String rawRefreshToken) {
        return renewed(rawRefreshToken).tokens();
    }

    /** {@link #refresh} for a caller that goes on to answer something else for the same person. */
    @Transactional(noRollbackFor = IdentityProblems.RefreshTokenReusedException.class)
    public Session renew(String rawRefreshToken) {
        return renewed(rawRefreshToken);
    }

    /** A renewed session and whose it is. */
    public record Session(UUID userId, TokenPair tokens) {}

    private Session renewed(String rawRefreshToken) {
        Instant now = clock.instant();
        RefreshToken presented = refreshTokens.findByTokenHashForUpdate(hash(rawRefreshToken))
                .orElseThrow(IdentityProblems::invalidRefreshToken);

        if (presented.wasRotated()) {
            int revoked = refreshTokens.revokeFamily(presented.familyId(), now);
            log.warn("refresh token reuse detected user={} family={} revoked={}", presented.userId(),
                    presented.familyId(), revoked);
            throw new IdentityProblems.RefreshTokenReusedException();
        }
        if (presented.isRevoked() || presented.isExpired(now)) {
            throw IdentityProblems.invalidRefreshToken();
        }
        AppUser user = users.findById(presented.userId()).filter(AppUser::isActive).orElse(null);
        if (user == null) {
            refreshTokens.revokeFamily(presented.familyId(), now);
            throw IdentityProblems.invalidRefreshToken();
        }

        String secret = newRefreshSecret();
        RefreshToken successor = RefreshToken.issue(UuidV7.next(clock), user.id(), presented.familyId(),
                hash(secret), now, now.plus(refreshTokenTtl));
        presented.rotateTo(successor.id(), now);
        refreshTokens.save(presented);
        refreshTokens.save(successor);
        IssuedToken access = accessTokens.forUser(user);
        return new Session(user.id(), new TokenPair(access.value(), secret, access.expiresInSeconds()));
    }

    /** Ends the session the token belongs to. Unknown tokens are ignored: logout is idempotent. */
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokens.findByTokenHash(hash(rawRefreshToken))
                .ifPresent(token -> refreshTokens.revokeFamily(token.familyId(), clock.instant()));
    }

    private TokenPair startSession(AppUser user, Instant now) {
        String secret = newRefreshSecret();
        refreshTokens.save(RefreshToken.issue(UuidV7.next(clock), user.id(), UuidV7.next(clock), hash(secret), now,
                now.plus(refreshTokenTtl)));
        IssuedToken access = accessTokens.forUser(user);
        return new TokenPair(access.value(), secret, access.expiresInSeconds());
    }

    /** A shared code is matched case-insensitively, in constant time, so it cannot be guessed by timing. */
    private boolean isSharedCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank() || sharedInviteCodes.isEmpty()) {
            return false;
        }
        byte[] given = codeBytes(rawCode);
        boolean match = false;
        for (byte[] code : sharedInviteCodes) {
            match |= MessageDigest.isEqual(code, given);
        }
        return match;
    }

    private static byte[] codeBytes(String code) {
        return code.strip().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
    }

    private Optional<Invite> findInvite(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(invites.findByCodeForUpdate(InviteCode.normalize(rawCode))
                .orElseThrow(() -> new InviteNotRedeemableException(InviteNotRedeemableException.Reason.UNKNOWN)));
    }

    /** BCrypt reads only 72 bytes; longer input can never be a valid password here, so it simply fails. */
    private boolean passwordMatches(String password, String hash) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            return false;
        }
        return inTurn(() -> passwordEncoder.matches(password, hash));
    }

    private <T> T inTurn(Supplier<T> hashingWork) {
        hashing.acquireUninterruptibly();
        try {
            return hashingWork.get();
        } finally {
            hashing.release();
        }
    }

    private String newRefreshSecret() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw IdentityProblems.invalidRefreshToken();
        }
        return TokenHash.sha256(rawToken);
    }
}
