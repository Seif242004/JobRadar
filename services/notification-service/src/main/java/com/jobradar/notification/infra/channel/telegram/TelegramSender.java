package com.jobradar.notification.infra.channel.telegram;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.domain.ChannelKind;
import java.net.URI;

/** Plain-text Telegram messages with an "Open in JobRadar" button. */
public class TelegramSender implements ChannelSender {

    private final TelegramApi api;

    public TelegramSender(TelegramApi api) {
        this.api = api;
    }

    @Override
    public ChannelKind kind() {
        return ChannelKind.TELEGRAM;
    }

    @Override
    public boolean configured() {
        return api.configured();
    }

    @Override
    public void send(OutboundMessage message, Destination destination) throws ChannelException {
        long chatId;
        try {
            chatId = Long.parseLong(destination.target());
        } catch (NumberFormatException e) {
            throw ChannelException.subscriptionGone("not a Telegram chat id");
        }
        String text = message.title() + (message.body() == null || message.body().isBlank() ? "" : "\n\n" + message.body());
        URI url = message.url();
        if (buttonAllowed(url)) {
            api.sendMessage(chatId, text, url);
        } else {
            // Telegram rejects buttons that point at localhost or plain http, which is what a laptop setup has.
            api.sendMessage(chatId, text + "\n\n" + url, null);
        }
    }

    static boolean buttonAllowed(URI url) {
        String host = url.getHost();
        return "https".equalsIgnoreCase(url.getScheme()) && host != null && !host.equals("localhost")
                && !host.startsWith("127.");
    }
}
