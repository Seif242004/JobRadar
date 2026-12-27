package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.SavedClosing;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;

class SavedClosingReminderTest {

    private final MatchStore matches = mock(MatchStore.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final SavedClosingReminder reminder = new SavedClosingReminder(matches, events,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void everySavedJobThatClosesWithinTwoDaysIsAnnounced() {
        var closing = new SavedClosing(UUID.randomUUID(), UUID.randomUUID(), NOW.plus(Duration.ofHours(30)));
        when(matches.claimSavedClosing(NOW, NOW.plus(Duration.ofHours(48)))).thenReturn(List.of(closing));

        assertThat(reminder.runNow()).isEqualTo(1);

        verify(events).publishEvent(new SavedJobClosing(closing.userId(), closing.postingId(), closing.deadline()));
    }

    @Test
    void aFailureNeverStopsTheStart() {
        when(matches.claimSavedClosing(any(), any())).thenThrow(new IllegalStateException("database away"));

        assertThat(reminder.runNow()).isZero();
        verifyNoInteractions(events);
    }
}
