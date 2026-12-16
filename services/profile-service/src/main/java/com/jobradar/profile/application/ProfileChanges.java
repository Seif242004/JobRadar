package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.ProfileRepository;
import java.time.Clock;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * The single place that announces profile changes. Each changing use case calls {@link #record} once,
 * inside its transaction, with every section it touched: Spring Modulith writes the event to the
 * outbox in the same transaction, so exactly one {@code profile.changed} leaves per commit, and none
 * if the transaction rolls back.
 */
@Component
public class ProfileChanges {

    private final ApplicationEventPublisher events;
    private final ProfileRepository profiles;
    private final Clock clock;

    public ProfileChanges(ApplicationEventPublisher events, ProfileRepository profiles, Clock clock) {
        this.events = events;
        this.profiles = profiles;
        this.clock = clock;
    }

    public void record(UUID userId, ProfileSection first, ProfileSection... more) {
        record(userId, EnumSet.of(first, more));
    }

    /** Does nothing for an empty set, so callers can collect sections conditionally. */
    public void record(UUID userId, Collection<ProfileSection> sections) {
        if (sections.isEmpty()) {
            return;
        }
        profiles.findById(userId).ifPresent(p -> p.touch(clock.instant()));
        events.publishEvent(new ProfileChanged(userId, Set.copyOf(EnumSet.copyOf(sections))));
    }
}
