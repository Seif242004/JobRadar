package com.jobradar.identity.application;

import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.identity.application.port.RefreshTokenRepository;
import com.jobradar.identity.application.port.UserRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The signed-in user's own account: read, rename, delete. */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration replayWindow;

    public AccountService(UserRepository users, RefreshTokenRepository refreshTokens, ApplicationEventPublisher events,
            Clock clock, IdentityProperties properties) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.events = events;
        this.clock = clock;
        this.replayWindow = properties.deletionReplay().window();
    }

    @Transactional(readOnly = true)
    public AppUser get(UUID userId) {
        return activeUser(userId);
    }

    @Transactional
    public AppUser rename(UUID userId, String displayName) {
        AppUser user = activeUser(userId);
        user.rename(displayName);
        return users.save(user);
    }

    /**
     * Soft-deletes and scrubs the account, signs out every session and publishes {@code user.deleted}
     * in the same transaction, so every other service erases this user's data.
     */
    @Transactional
    public void delete(UUID userId) {
        AppUser user = activeUser(userId);
        Instant now = clock.instant();
        user.delete(now);
        users.save(user);
        int revoked = refreshTokens.revokeAllForUser(userId, now);
        events.publishEvent(new UserDeleted(userId));
        log.info("user deleted id={} sessionsRevoked={}", userId, revoked);
    }

    /**
     * Announces recent deletions again. Consumers are idempotent, and a service that was down (or whose
     * consumer failed into the dead-letter topic) still erases the user within the window.
     */
    @Transactional
    public int replayRecentDeletions() {
        List<AppUser> deleted = users.findDeletedSince(clock.instant().minus(replayWindow));
        deleted.forEach(user -> events.publishEvent(new UserDeleted(user.id())));
        return deleted.size();
    }

    private AppUser activeUser(UUID userId) {
        return users.findById(userId).filter(AppUser::isActive).orElseThrow(IdentityProblems::accountNotFound);
    }
}
