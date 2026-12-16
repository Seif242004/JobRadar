package com.jobradar.identity.infra.scheduling;

import com.jobradar.identity.application.AccountService;
import com.jobradar.identity.application.LoginAttemptGuard;
import com.jobradar.identity.application.SigningKeyRotation;
import com.jobradar.identity.application.port.RefreshTokenRepository;
import com.jobradar.identity.config.IdentityProperties;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Housekeeping on timers. Each job is a thin trigger around an application use case, so the logic
 * stays testable without waiting for a clock.
 */
@Component
public class IdentityMaintenanceJobs {

    private static final Logger log = LoggerFactory.getLogger(IdentityMaintenanceJobs.class);
    /** Expired refresh tokens are kept a little longer so a late replay still reads as "expired", not "unknown". */
    private static final Duration EXPIRED_TOKEN_RETENTION = Duration.ofDays(7);

    private final SigningKeyRotation keyRotation;
    private final AccountService accounts;
    private final LoginAttemptGuard loginGuard;
    private final RefreshTokenRepository refreshTokens;
    private final IdentityProperties properties;
    private final Clock clock;

    public IdentityMaintenanceJobs(SigningKeyRotation keyRotation, AccountService accounts,
            LoginAttemptGuard loginGuard, RefreshTokenRepository refreshTokens, IdentityProperties properties,
            Clock clock) {
        this.keyRotation = keyRotation;
        this.accounts = accounts;
        this.loginGuard = loginGuard;
        this.refreshTokens = refreshTokens;
        this.properties = properties;
        this.clock = clock;
    }

    /** Checks hourly whether the active signing key is older than the rotation period. */
    @Scheduled(initialDelayString = "${jobradar.identity.keys.check-interval:PT1H}",
            fixedDelayString = "${jobradar.identity.keys.check-interval:PT1H}")
    public void rotateSigningKeyIfDue() {
        if (keyRotation.rotateIfDue()) {
            log.info("signing key rotated on schedule");
        }
    }

    /** Nightly: re-announce deletions of the last week (docs/v2/04-data-model.md, "Deleting a user"). */
    @Scheduled(cron = "${jobradar.identity.deletion-replay.cron:0 30 3 * * *}", zone = "UTC")
    public void replayRecentDeletions() {
        if (!properties.deletionReplay().enabled()) {
            return;
        }
        int count = accounts.replayRecentDeletions();
        if (count > 0) {
            log.info("re-published user.deleted for {} recent deletion(s)", count);
        }
    }

    @Scheduled(cron = "${jobradar.identity.refresh-token-cleanup.cron:0 0 4 * * *}", zone = "UTC")
    @Transactional
    public void deleteExpiredRefreshTokens() {
        int deleted = refreshTokens.deleteExpiredBefore(clock.instant().minus(EXPIRED_TOKEN_RETENTION));
        if (deleted > 0) {
            log.info("deleted {} expired refresh token(s)", deleted);
        }
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT5M")
    public void purgeLoginCounters() {
        loginGuard.purgeStale();
    }
}
