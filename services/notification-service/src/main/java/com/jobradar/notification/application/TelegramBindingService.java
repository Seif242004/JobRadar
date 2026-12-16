package com.jobradar.notification.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.application.port.TelegramBindingRepository;
import com.jobradar.notification.application.port.TelegramBot;
import com.jobradar.notification.application.view.TelegramBindingView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import com.jobradar.notification.domain.TelegramBinding;
import com.jobradar.starter.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Links a Telegram chat to an account with a one-time code. The web app asks for a code and opens
 * {@code https://t.me/<bot>?start=<code>}; Telegram then delivers {@code /start <code>} from the user's
 * chat (by webhook or by the getUpdates poller), which proves that chat belongs to the code's owner.
 */
@Service
public class TelegramBindingService {

    private static final Logger log = LoggerFactory.getLogger(TelegramBindingService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    /** 18 random bytes: 24 base64url characters, inside Telegram's 64-character start parameter limit. */
    private static final int CODE_BYTES = 18;
    private static final Pattern START = Pattern.compile("^/start(?:@\\w+)?\\s+([A-Za-z0-9_-]{8,64})\\s*$");
    /** Bound and expired codes are kept a day, so a late status poll still gets an answer. */
    private static final Duration KEEP = Duration.ofDays(1);

    static final String CONNECTED = "Connected. JobRadar will send your apply-now alerts and matches to this chat.";
    static final String EXPIRED = "This link has expired or was already used. Open Settings > Channels in JobRadar"
            + " to get a new one.";
    static final String HELP = "To connect this chat, open Settings > Channels in JobRadar and tap Connect Telegram.";

    private final TelegramBindingRepository bindings;
    private final SubscriptionRepository subscriptions;
    private final TelegramBot bot;
    private final NotificationSettings settings;
    private final Clock clock;

    public TelegramBindingService(TelegramBindingRepository bindings, SubscriptionRepository subscriptions,
            TelegramBot bot, NotificationSettings settings, Clock clock) {
        this.bindings = bindings;
        this.subscriptions = subscriptions;
        this.bot = bot;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional
    public TelegramBindingView start(UUID userId) {
        String username = bot.configured() ? bot.username().orElse(null) : null;
        if (username == null) {
            throw ApiException.unavailable("telegram-disabled", "Telegram is not set up",
                    "This server has no Telegram bot, so Telegram notifications are off.");
        }
        String code = newCode();
        Instant now = clock.instant();
        TelegramBinding binding = bindings.save(
                TelegramBinding.start(hash(code), userId, now, now.plus(settings.telegram().bindingTtl())));
        return view(code, username, binding, now);
    }

    @Transactional(readOnly = true)
    public TelegramBindingView status(UUID userId, String code) {
        TelegramBinding binding = bindings.findById(hash(code))
                .filter(b -> b.userId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("Telegram binding", "code"));
        return view(code, bot.username().orElse(""), binding, clock.instant());
    }

    /**
     * Handles a text message sent to the bot. Only {@code /start <code>} does anything; the chat is told
     * what happened either way.
     *
     * @return the channel the chat is now bound to, when it was a valid code
     */
    @Transactional
    public Optional<UUID> onMessage(long chatId, String text) {
        Matcher m = START.matcher(text == null ? "" : text.strip());
        if (!m.matches()) {
            bot.reply(chatId, HELP);
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<TelegramBinding> found = bindings.findById(hash(m.group(1)))
                .filter(b -> b.status(now) == TelegramBinding.Status.PENDING);
        if (found.isEmpty()) {
            bot.reply(chatId, EXPIRED);
            return Optional.empty();
        }
        TelegramBinding binding = found.get();
        String target = Long.toString(chatId);
        ChannelSubscription subscription = subscriptions
                .findByUserIdAndKindAndTarget(binding.userId(), ChannelKind.TELEGRAM, target)
                .map(existing -> {
                    existing.setEnabled(true, now);
                    return existing;
                })
                .orElseGet(() -> ChannelSubscription.telegram(UuidV7.next(clock), binding.userId(), chatId, now));
        subscription = subscriptions.save(subscription);
        binding.bind(subscription.id(), now);
        bindings.save(binding);
        log.info("Telegram chat bound to user {} as channel {}", binding.userId(), subscription.id());
        bot.reply(chatId, CONNECTED);
        return Optional.of(subscription.id());
    }

    @Transactional
    public int purgeOld() {
        return bindings.deleteExpiredBefore(clock.instant().minus(KEEP));
    }

    private TelegramBindingView view(String code, String username, TelegramBinding binding, Instant now) {
        return new TelegramBindingView(code, "https://t.me/" + username + "?start=" + code,
                binding.status(now).name(), binding.expiresAt(), binding.subscriptionId());
    }

    private static String newCode() {
        byte[] bytes = new byte[CODE_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every JDK", e);
        }
    }
}
