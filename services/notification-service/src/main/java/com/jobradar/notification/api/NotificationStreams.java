package com.jobradar.notification.api;

import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.port.LiveFeed;
import com.jobradar.notification.application.view.NotificationView;
import java.io.IOException;
import java.time.Duration;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The open web app tabs of each user, as Server-Sent Events emitters, and the {@link LiveFeed} that
 * pushes new notifications to them. Events are {@code event: notification} with the notification JSON;
 * a comment every 25 seconds keeps proxies from closing an idle stream.
 *
 * <p>The registry is in memory, so it only reaches tabs connected to this instance. With more than one
 * instance, {@link #publish} must be fanned out: each instance subscribes to a Redis pub/sub channel (or
 * a Kafka topic consumed with a unique group per instance) and delivers to its own emitters. One
 * instance is enough for this deployment.
 */
@Component
public class NotificationStreams implements LiveFeed {

    private static final Logger log = LoggerFactory.getLogger(NotificationStreams.class);
    static final String EVENT = "notification";

    private final Map<UUID, Deque<SseEmitter>> streams = new ConcurrentHashMap<>();
    private final NotificationSettings.Sse settings;
    private final Function<Duration, SseEmitter> emitters;

    @Autowired
    public NotificationStreams(NotificationSettings settings) {
        this(settings.sse(), timeout -> new SseEmitter(timeout.toMillis()));
    }

    /** @param emitters makes an emitter for the given timeout; tests pass a recording one */
    NotificationStreams(NotificationSettings.Sse settings, Function<Duration, SseEmitter> emitters) {
        this.settings = settings;
        this.emitters = emitters;
    }

    /** Opens a stream for one tab. Beyond the per-user limit the oldest tab's stream is closed. */
    public SseEmitter open(UUID userId) {
        SseEmitter emitter = emitters.apply(settings.timeout());
        Deque<SseEmitter> userStreams = streams.computeIfAbsent(userId, id -> new ConcurrentLinkedDeque<>());
        userStreams.addLast(emitter);
        Runnable remove = () -> remove(userId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        while (userStreams.size() > settings.maxStreamsPerUser()) {
            SseEmitter oldest = userStreams.pollFirst();
            if (oldest != null) {
                oldest.complete();
            }
        }
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException e) {
            remove.run();
        }
        return emitter;
    }

    @Override
    public void publish(UUID userId, NotificationView notification) {
        for (SseEmitter emitter : List.copyOf(streams.getOrDefault(userId, new ConcurrentLinkedDeque<>()))) {
            send(userId, emitter, SseEmitter.event().id(notification.id().toString()).name(EVENT)
                    .data(notification, MediaType.APPLICATION_JSON));
        }
    }

    /** Closes every stream of a user (account deleted). */
    @Override
    public void disconnect(UUID userId) {
        Deque<SseEmitter> userStreams = streams.remove(userId);
        if (userStreams != null) {
            userStreams.forEach(SseEmitter::complete);
        }
    }

    @Scheduled(fixedDelayString = "${jobradar.notification.sse.heartbeat:25s}")
    public void heartbeat() {
        streams.forEach((userId, userStreams) -> List.copyOf(userStreams)
                .forEach(emitter -> send(userId, emitter, SseEmitter.event().comment("heartbeat"))));
    }

    int openStreams(UUID userId) {
        Deque<SseEmitter> userStreams = streams.get(userId);
        return userStreams == null ? 0 : userStreams.size();
    }

    private void send(UUID userId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            // The tab went away; the servlet container reports it as a failed write.
            log.debug("Dropping a closed stream of user {}", userId);
            remove(userId, emitter);
            emitter.completeWithError(e);
        }
    }

    private void remove(UUID userId, SseEmitter emitter) {
        streams.computeIfPresent(userId, (id, userStreams) -> {
            userStreams.remove(emitter);
            return userStreams.isEmpty() ? null : userStreams;
        });
    }
}
