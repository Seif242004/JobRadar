package com.jobradar.notification.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.TelegramBindingService;
import com.jobradar.notification.application.view.TelegramBindingView;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Telegram chat binding. The web app starts a binding and opens the returned t.me link; the user taps
 * Start, and Telegram delivers {@code /start <code>} to the webhook here (or to the poller). The web app
 * polls the binding until it is BOUND.
 */
@RestController
@RequestMapping("/channels/telegram")
class TelegramController {

    /** The parts of a Telegram Update this service reads; everything else is ignored. */
    record Update(@JsonProperty("update_id") long updateId, Message message) {}

    record Message(Chat chat, String text) {}

    record Chat(long id) {}

    static final String SECRET_HEADER = "X-Telegram-Bot-Api-Secret-Token";

    private final TelegramBindingService bindings;
    private final NotificationSettings settings;

    TelegramController(TelegramBindingService bindings, NotificationSettings settings) {
        this.bindings = bindings;
        this.settings = settings;
    }

    @PostMapping("/bind")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A one-time code and the t.me link that sends it to the bot; valid 15 minutes")
    TelegramBindingView bind(CurrentUser user) {
        return bindings.start(user.id());
    }

    @GetMapping("/bind/{code}")
    TelegramBindingView status(CurrentUser user, @PathVariable String code) {
        return bindings.status(user.id(), code);
    }

    /**
     * Called by Telegram (setWebhook with secret_token). Public, so the shared secret is the only proof the
     * call comes from Telegram; it is compared in constant time. Always 200 for a valid secret, otherwise
     * Telegram keeps re-sending an update it considers failed.
     */
    @PostMapping("/webhook")
    ResponseEntity<Void> webhook(@RequestHeader(name = SECRET_HEADER, required = false) String secret,
            @RequestBody Update update) {
        String expected = settings.telegram().webhookSecret();
        if (expected == null || secret == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.forbidden("unknown webhook caller");
        }
        if (update.message() != null && update.message().chat() != null && update.message().text() != null) {
            bindings.onMessage(update.message().chat().id(), update.message().text());
        }
        return ResponseEntity.ok().build();
    }
}
