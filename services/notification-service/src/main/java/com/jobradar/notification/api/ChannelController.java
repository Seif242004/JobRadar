package com.jobradar.notification.api;

import com.jobradar.notification.application.ChannelService;
import com.jobradar.notification.application.view.ChannelView;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where pushes go: ntfy topics, email addresses, browsers. Telegram chats are added by binding. */
@RestController
@RequestMapping("/channels")
class ChannelController {

    record WebPushKey(String publicKey) {}

    private final ChannelService channels;

    ChannelController(ChannelService channels) {
        this.channels = channels;
    }

    @GetMapping
    List<ChannelView> list(CurrentUser user) {
        return channels.list(user.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ChannelView add(CurrentUser user, @Valid @RequestBody ChannelRequest request) {
        return channels.add(user.id(), request.toNewChannel());
    }

    @PutMapping("/{id}")
    ChannelView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody ChannelUpdateRequest request) {
        return channels.update(user.id(), id, request.target(), request.enabled());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(CurrentUser user, @PathVariable UUID id) {
        channels.delete(user.id(), id);
    }

    @PostMapping("/{id}/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Sends a test message now; 502 with the channel's error when it fails")
    void test(CurrentUser user, @PathVariable UUID id) {
        channels.test(user.id(), id);
    }

    @GetMapping("/web-push/key")
    @Operation(summary = "The VAPID public key for PushManager.subscribe({applicationServerKey})")
    WebPushKey webPushKey() {
        return channels.webPushPublicKey().map(WebPushKey::new)
                .orElseThrow(() -> ApiException.unavailable("web-push-disabled", "Web Push is not set up",
                        "This server has no VAPID keys, so browser notifications are off."));
    }
}
