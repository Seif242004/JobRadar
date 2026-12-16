package com.jobradar.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jobradar.notification.TestClock;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.TelegramBindingRepository;
import com.jobradar.notification.application.port.TelegramBot;
import com.jobradar.notification.application.view.TelegramBindingView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.TelegramBinding;
import com.jobradar.starter.web.ApiException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class TelegramBindingServiceTest {

    static final UUID USER = UUID.randomUUID();
    static final long CHAT = 424242L;

    final TestClock clock = TestClock.at("2026-12-16T10:00:00Z");
    final Map<String, TelegramBinding> stored = new HashMap<>();
    final TelegramBindingRepository bindings = mock(TelegramBindingRepository.class);
    final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    final TelegramBot bot = mock(TelegramBot.class);
    final TelegramBindingService service =
            new TelegramBindingService(bindings, subscriptions, bot, NotificationSettings.defaults(), clock);

    @BeforeEach
    void setUp() {
        given(bot.configured()).willReturn(true);
        given(bot.username()).willReturn(Optional.of("JobRadarBot"));
        given(bindings.save(any())).willAnswer(i -> {
            TelegramBinding b = i.getArgument(0);
            stored.put(b.codeHash(), b);
            return b;
        });
        given(bindings.findById(any())).willAnswer(i -> Optional.ofNullable(stored.get(i.<String>getArgument(0))));
        given(subscriptions.findByUserIdAndKindAndTarget(any(), any(), any())).willReturn(Optional.empty());
        given(subscriptions.save(any())).willAnswer(i -> i.getArgument(0));
    }

    @Test
    void startGivesADeepLinkAndStoresOnlyTheCodesHash() {
        TelegramBindingView view = service.start(USER);

        assertThat(view.code()).matches("[A-Za-z0-9_-]{24}");
        assertThat(view.link()).isEqualTo("https://t.me/JobRadarBot?start=" + view.code());
        assertThat(view.status()).isEqualTo("PENDING");
        assertThat(view.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(stored).containsOnlyKeys(TelegramBindingService.hash(view.code()));
    }

    @Test
    void startNeedsABot() {
        given(bot.configured()).willReturn(false);

        assertThatThrownBy(() -> service.start(USER)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void theStartMessageBindsTheChat() {
        String code = service.start(USER).code();

        Optional<UUID> channel = service.onMessage(CHAT, "/start " + code);

        ArgumentCaptor<ChannelSubscription> saved = ArgumentCaptor.forClass(ChannelSubscription.class);
        then(subscriptions).should().save(saved.capture());
        assertThat(saved.getValue().kind()).isEqualTo(ChannelKind.TELEGRAM);
        assertThat(saved.getValue().target()).isEqualTo("424242");
        assertThat(saved.getValue().userId()).isEqualTo(USER);
        assertThat(channel).contains(saved.getValue().id());
        then(bot).should().reply(CHAT, TelegramBindingService.CONNECTED);

        TelegramBindingView status = service.status(USER, code);
        assertThat(status.status()).isEqualTo("BOUND");
        assertThat(status.channelId()).isEqualTo(saved.getValue().id());
    }

    @Test
    void aCodeWorksOnce() {
        String code = service.start(USER).code();
        service.onMessage(CHAT, "/start " + code);

        assertThat(service.onMessage(999L, "/start " + code)).isEmpty();
        then(bot).should().reply(999L, TelegramBindingService.EXPIRED);
    }

    @Test
    void anExpiredCodeIsRefused() {
        String code = service.start(USER).code();
        clock.advance(Duration.ofMinutes(16));

        assertThat(service.onMessage(CHAT, "/start@JobRadarBot " + code)).isEmpty();
        then(bot).should().reply(CHAT, TelegramBindingService.EXPIRED);
        then(subscriptions).should(never()).save(any());
    }

    @Test
    void anythingElseGetsHelp() {
        assertThat(service.onMessage(CHAT, "hello")).isEmpty();
        assertThat(service.onMessage(CHAT, null)).isEmpty();
        then(bot).should(org.mockito.Mockito.times(2)).reply(CHAT, TelegramBindingService.HELP);
    }

    @Test
    void anotherUsersCodeIsNotFound() {
        String code = service.start(USER).code();

        assertThatThrownBy(() -> service.status(UUID.randomUUID(), code)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
