package com.jobradar.notification.application.view;

import java.time.Instant;
import java.util.UUID;

/**
 * A Telegram binding in progress.
 *
 * @param code      the one-time code; also the {@code start} parameter of {@code link}
 * @param link      opens the bot in Telegram with the code pre-filled
 * @param status    PENDING, BOUND or EXPIRED
 * @param channelId the TELEGRAM channel once bound
 */
public record TelegramBindingView(String code, String link, String status, Instant expiresAt, UUID channelId) {}
