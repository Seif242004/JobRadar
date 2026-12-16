package com.jobradar.profile.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.ProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class ProfileChangesTest {

    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ProfileRepository profiles = mock(ProfileRepository.class);
    private final ProfileChanges changes = new ProfileChanges(events, profiles,
            Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC));

    @Test
    void publishesOneEventWithEverySection() {
        UUID userId = UUID.randomUUID();
        when(profiles.findById(userId)).thenReturn(Optional.empty());
        changes.record(userId, ProfileSection.BULLETS, ProfileSection.BASE_CVS);

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isEqualTo(
                new ProfileChanged(userId, Set.of(ProfileSection.BULLETS, ProfileSection.BASE_CVS)));
    }

    @Test
    void nothingChangedMeansNoEvent() {
        changes.record(UUID.randomUUID(), Set.of());
        verify(events, never()).publishEvent(any(Object.class));
    }
}
