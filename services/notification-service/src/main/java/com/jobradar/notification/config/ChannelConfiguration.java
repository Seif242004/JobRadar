package com.jobradar.notification.config;

import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.TelegramBindingService;
import com.jobradar.notification.infra.channel.ChannelHttp;
import com.jobradar.notification.infra.channel.email.EmailSender;
import com.jobradar.notification.infra.channel.ntfy.NtfySender;
import com.jobradar.notification.infra.channel.telegram.TelegramApi;
import com.jobradar.notification.infra.channel.telegram.TelegramSender;
import com.jobradar.notification.infra.channel.telegram.TelegramUpdatePoller;
import com.jobradar.notification.infra.channel.webpush.Aes128Gcm;
import com.jobradar.notification.infra.channel.webpush.VapidSigner;
import com.jobradar.notification.infra.channel.webpush.WebPushSender;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

/**
 * The external channels. Each one is always registered and reports {@code configured()}: a channel
 * without its settings (no bot token, no VAPID keys, no SMTP host) skips its deliveries with a reason
 * instead of failing them, and the settings page can say why.
 */
@Configuration(proxyBeanMethods = false)
public class ChannelConfiguration {

    @Bean
    ChannelHttp channelHttp() {
        return ChannelHttp.withDefaults();
    }

    @Bean
    NtfySender ntfySender(ChannelHttp http, JsonMapper json, NotificationSettings settings) {
        return new NtfySender(http, json, settings.ntfy());
    }

    @Bean
    TelegramApi telegramApi(ChannelHttp http, JsonMapper json, NotificationSettings settings) {
        return new TelegramApi(http, json, settings.telegram());
    }

    @Bean
    TelegramSender telegramSender(TelegramApi api) {
        return new TelegramSender(api);
    }

    /** Spring Mail creates the mail sender only when {@code spring.mail.host} is set (SMTP_HOST). */
    @Bean
    EmailSender emailSender(ObjectProvider<JavaMailSender> mail, NotificationSettings settings) {
        return new EmailSender(mail.getIfAvailable(), settings.email().from());
    }

    @Bean
    WebPushSender webPushSender(ChannelHttp http, JsonMapper json, NotificationSettings settings, Clock clock) {
        NotificationSettings.WebPush webPush = settings.webPush();
        VapidSigner vapid = webPush.configured()
                ? new VapidSigner(webPush.publicKey(), webPush.privateKey(), webPush.subject(), clock)
                : null;
        return new WebPushSender(http, json, webPush, vapid, new Aes128Gcm());
    }

    /** getUpdates long polling, for a bot without a public webhook URL. One instance only. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBooleanProperty(name = "jobradar.notification.telegram.polling-enabled")
    static class TelegramPolling {

        @Bean
        TelegramUpdatePoller telegramUpdatePoller(TelegramApi api, TelegramBindingService bindings) {
            return new TelegramUpdatePoller(api, bindings);
        }

        @Bean
        TelegramPollingJob telegramPollingJob(TelegramUpdatePoller poller, TelegramApi api) {
            return new TelegramPollingJob(poller, api);
        }
    }

    /** Runs the long poll back to back; each poll waits up to 20 s at Telegram for new messages. */
    record TelegramPollingJob(TelegramUpdatePoller poller, TelegramApi api) {

        @Scheduled(fixedDelay = 1000, initialDelay = 5000)
        public void poll() {
            if (api.configured()) {
                poller.pollOnce();
            }
        }
    }
}
