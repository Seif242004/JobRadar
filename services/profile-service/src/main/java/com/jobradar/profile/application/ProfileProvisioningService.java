package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.ProfileStore;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates profiles when users register and erases them when users leave. */
@Service
public class ProfileProvisioningService {

    private static final Logger log = LoggerFactory.getLogger(ProfileProvisioningService.class);

    private final ProfileStore store;
    private final CvHeaderRepository headers;
    private final ProfileChanges changes;
    private final IdempotentConsumer idempotency;
    private final Clock clock;

    public ProfileProvisioningService(ProfileStore store, CvHeaderRepository headers, ProfileChanges changes,
            IdempotentConsumer idempotency, Clock clock) {
        this.store = store;
        this.headers = headers;
        this.changes = changes;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    /**
     * Get-or-create for write paths: a user may call the API before their {@code user.registered}
     * event arrives, and the profile must exist for the foreign keys.
     */
    @Transactional
    public void ensureProfile(UUID userId) {
        if (store.provision(userId, clock.instant())) {
            changes.record(userId, ProfileSection.PREFERENCES, ProfileSection.HEADER);
        }
    }

    /** Creates an empty profile with default preferences, pre-filling the header from the account. */
    @Transactional
    public void onUserRegistered(UUID eventId, UserRegistered event) {
        if (!idempotency.firstDelivery(eventId)) {
            log.debug("Skipping duplicate user.registered {}", eventId);
            return;
        }
        boolean created = store.provision(event.userId(), clock.instant());
        boolean headerFilled = headers.findById(event.userId())
                .map(h -> h.fillMissing(new HeaderValues(event.displayName(), null, event.email(), null, null,
                        List.of(), List.of(), List.of(), List.of()), clock.instant()))
                .orElse(false);
        if (created || headerFilled) {
            changes.record(event.userId(), ProfileSection.PREFERENCES, ProfileSection.HEADER);
        }
        log.info("Profile provisioned for user {} (created={})", event.userId(), created);
    }

    /** Erases every row of the user. No event follows: other services react to user.deleted themselves. */
    @Transactional
    public void onUserDeleted(UUID eventId, UserDeleted event) {
        if (!idempotency.firstDelivery(eventId)) {
            log.debug("Skipping duplicate user.deleted {}", eventId);
            return;
        }
        boolean existed = store.erase(event.userId());
        log.info("Profile erased for user {} (existed={})", event.userId(), existed);
    }
}
