package com.jobradar.application.application;

import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.port.ProfileDirectory;
import com.jobradar.application.application.port.ProfileDirectory.ProfileFacts;
import com.jobradar.application.domain.DailyCap;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * What one approval request knows about the user, fetched from profile-service at most once per request
 * (a bulk approval of twenty items makes one profile call).
 */
final class ApprovalContext {

    private final UUID userId;
    private final ProfileDirectory profiles;
    private final ApplicationSettings settings;
    private Optional<ProfileFacts> profile;

    ApprovalContext(UUID userId, ProfileDirectory profiles, ApplicationSettings settings) {
        this.userId = userId;
        this.profiles = profiles;
        this.settings = settings;
    }

    UUID userId() {
        return userId;
    }

    /**
     * The user's profile; empty when they have none yet. An unavailable profile-service is an error,
     * not the default cap: approving against a cap we could not read could exceed the user's own limit.
     */
    Optional<ProfileFacts> profile() {
        if (profile == null) {
            try {
                profile = profiles.find(userId);
            } catch (DownstreamException e) {
                throw Problems.downstream(e.service());
            }
        }
        return profile;
    }

    DailyCap cap() {
        Integer limit = profile().map(ProfileFacts::dailyApplicationCap).orElse(settings.defaultDailyCap());
        ZoneId zone = profile().map(ProfileFacts::timezone).flatMap(ApprovalContext::zone).orElse(settings.capZone());
        return DailyCap.of(limit, zone);
    }

    static Optional<ZoneId> zone(String id) {
        try {
            return Optional.of(ZoneId.of(id));
        } catch (DateTimeException | NullPointerException e) {
            return Optional.empty();
        }
    }
}
