package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.CLOCK;
import static com.jobradar.profile.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.ProfileStore;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.starter.events.IdempotentConsumer;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProfileProvisioningServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final ProfileStore store = mock(ProfileStore.class);
    private final CvHeaderRepository headers = mock(CvHeaderRepository.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private final IdempotentConsumer idempotency = mock(IdempotentConsumer.class);
    private final ProfileProvisioningService service =
            new ProfileProvisioningService(store, headers, changes, idempotency, CLOCK);

    @Test
    void registrationCreatesTheProfileAndPrefillsTheHeader() {
        CvHeader header = CvHeader.create(userId, HeaderValues.empty(), NOW);
        when(idempotency.firstDelivery(eventId)).thenReturn(true);
        when(store.provision(userId, NOW)).thenReturn(true);
        when(headers.findById(userId)).thenReturn(Optional.of(header));

        service.onUserRegistered(eventId, new UserRegistered(userId, "jane@example.com", "Jane Doe"));

        assertThat(header.values().fullName()).isEqualTo("Jane Doe");
        assertThat(header.values().email()).isEqualTo("jane@example.com");
        verify(changes).record(userId, ProfileSection.PREFERENCES, ProfileSection.HEADER);
    }

    @Test
    void aRedeliveredEventIsSkipped() {
        when(idempotency.firstDelivery(eventId)).thenReturn(false);

        service.onUserRegistered(eventId, new UserRegistered(userId, "jane@example.com", "Jane Doe"));
        service.onUserDeleted(eventId, new UserDeleted(userId));

        verifyNoInteractions(store, headers, changes);
    }

    @Test
    void deletionErasesEverythingWithoutAnEvent() {
        when(idempotency.firstDelivery(eventId)).thenReturn(true);

        service.onUserDeleted(eventId, new UserDeleted(userId));

        verify(store).erase(userId);
        verifyNoInteractions(changes);
    }

    @Test
    void anExistingProfileIsNotAnnouncedAgain() {
        when(store.provision(userId, NOW)).thenReturn(false);
        service.ensureProfile(userId);
        verifyNoInteractions(changes);
    }
}
