package com.jobradar.notification.infra.channel.telegram;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.TelegramBindingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Completes chat bindings by long polling getUpdates, for setups without a public URL for the webhook (a
 * laptop). Run it on one instance only: Telegram hands each update to one getUpdates caller, and a
 * webhook and polling cannot both be active for a bot. The offset lives in memory; after a restart
 * Telegram re-sends unconfirmed updates, which is harmless because a code binds only once.
 */
public class TelegramUpdatePoller {

    private static final Logger log = LoggerFactory.getLogger(TelegramUpdatePoller.class);
    private static final int LONG_POLL_SECONDS = 20;

    private final TelegramApi api;
    private final TelegramBindingService bindings;
    private long offset;

    public TelegramUpdatePoller(TelegramApi api, TelegramBindingService bindings) {
        this.api = api;
        this.bindings = bindings;
    }

    /** One long poll; the scheduler calls it again as soon as it returns. */
    public void pollOnce() {
        try {
            TelegramApi.Updates updates = api.getUpdates(offset, LONG_POLL_SECONDS);
            for (TelegramApi.IncomingMessage message : updates.messages()) {
                try {
                    bindings.onMessage(message.chatId(), message.text());
                } catch (RuntimeException e) {
                    log.warn("Telegram update {} failed", message.updateId(), e);
                }
            }
            offset = updates.nextOffset();
        } catch (ChannelException e) {
            log.warn("Telegram getUpdates failed: {}", e.getMessage());
        }
    }
}
