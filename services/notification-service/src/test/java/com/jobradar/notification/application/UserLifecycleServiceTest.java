package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.LiveFeed;
import com.jobradar.notification.application.port.PreferenceRepository;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.UserDataEraser;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.NotificationPreference;
import com.jobradar.starter.events.IdempotentConsumer;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class UserLifecycleServiceTest {

    static final UUID USER = UUID.randomUUID();

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final PreferenceRepository preferenceRepository = mock(PreferenceRepository.class);
    final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    final UserDataEraser eraser = mock(UserDataEraser.class);
    final LiveFeed liveFeed = mock(LiveFeed.class);
    final IdempotentConsumer idempotency = mock(IdempotentConsumer.class);
    final UserLifecycleService service = new UserLifecycleService(new PreferencesService(preferenceRepository, clock),
            subscriptions, eraser, liveFeed, idempotency, clock);

    @BeforeEach
    void setUp() {
        given(idempotency.firstDelivery(any())).willReturn(true);
        given(preferenceRepository.findById(USER)).willReturn(Optional.empty());
        given(preferenceRepository.save(any())).willAnswer(i -> i.getArgument(0));
    }

    @Test
    void aNewAccountGetsDefaultsAndAnEmailChannelThatStartsOff() {
        service.onRegistered(UUID.randomUUID(), new UserRegistered(USER, "Sara@Example.com", "Sara"));

        ArgumentCaptor<NotificationPreference> preference = ArgumentCaptor.forClass(NotificationPreference.class);
        then(preferenceRepository).should().save(preference.capture());
        assertThat(preference.getValue().email()).isEqualTo("Sara@Example.com");
        assertThat(preference.getValue().timezone()).isEqualTo("Africa/Cairo");

        ArgumentCaptor<ChannelSubscription> channel = ArgumentCaptor.forClass(ChannelSubscription.class);
        then(subscriptions).should().save(channel.capture());
        assertThat(channel.getValue().kind()).isEqualTo(ChannelKind.EMAIL);
        assertThat(channel.getValue().target()).isEqualTo("sara@example.com");
        assertThat(channel.getValue().enabled()).isFalse();
    }

    @Test
    void anExistingEmailChannelIsKept() {
        given(subscriptions.existsByUserIdAndKind(USER, ChannelKind.EMAIL)).willReturn(true);

        service.onRegistered(UUID.randomUUID(), new UserRegistered(USER, "sara@example.com", "Sara"));

        then(subscriptions).should(never()).save(any());
    }

    @Test
    void anUnusableAddressStillCreatesThePreferences() {
        service.onRegistered(UUID.randomUUID(), new UserRegistered(USER, "not-an-address", "Sara"));

        then(preferenceRepository).should().save(any());
        then(subscriptions).should(never()).save(any());
    }

    @Test
    void aDeletedAccountIsErasedAndItsStreamsClosed() {
        service.onDeleted(UUID.randomUUID(), new UserDeleted(USER));

        then(eraser).should().erase(USER);
        then(liveFeed).should().disconnect(USER);
    }

    @Test
    void aRedeliveredDeletionDoesNothing() {
        given(idempotency.firstDelivery(any())).willReturn(false);

        service.onDeleted(UUID.randomUUID(), new UserDeleted(USER));

        then(eraser).shouldHaveNoInteractions();
    }
}
