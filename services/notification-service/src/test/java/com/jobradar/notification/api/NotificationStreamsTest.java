package com.jobradar.notification.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.view.NotificationView;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class NotificationStreamsTest {

    /** Records what would be written to the tab instead of writing it. */
    static final class RecordingEmitter extends SseEmitter {
        final List<String> events = new ArrayList<>();
        final List<Object> payloads = new ArrayList<>();
        boolean completed;
        boolean broken;

        RecordingEmitter(Duration timeout) {
            super(timeout.toMillis());
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (broken) {
                throw new IOException("Broken pipe");
            }
            StringBuilder text = new StringBuilder();
            builder.build().forEach(part -> {
                if (part.getData() instanceof String s) {
                    text.append(s);
                } else {
                    payloads.add(part.getData());
                }
            });
            events.add(text.toString());
        }

        @Override
        public synchronized void complete() {
            completed = true;
        }

        @Override
        public synchronized void completeWithError(Throwable ex) {
            completed = true;
        }
    }

    final List<RecordingEmitter> created = new ArrayList<>();
    final NotificationStreams streams = new NotificationStreams(new NotificationSettings.Sse(null, null, 2), timeout -> {
        RecordingEmitter e = new RecordingEmitter(timeout);
        created.add(e);
        return e;
    });
    final UUID user = UUID.randomUUID();

    @Test
    void aNewStreamIsConfirmedAtOnce() {
        streams.open(user);

        assertThat(created.getFirst().events).containsExactly(":connected\n\n");
        assertThat(streams.openStreams(user)).isEqualTo(1);
    }

    @Test
    void aNotificationReachesEveryTabOfItsUserOnly() {
        streams.open(user);
        streams.open(user);
        streams.open(UUID.randomUUID());
        NotificationView view = view();

        streams.publish(user, view);

        assertThat(created.get(0).events).last().asString().contains("id:" + view.id(), "event:notification");
        assertThat(created.get(1).payloads).containsExactly(view);
        assertThat(created.get(2).payloads).isEmpty();
    }

    @Test
    void aClosedTabIsDropped() {
        streams.open(user);
        streams.open(user);
        created.getFirst().broken = true;

        streams.publish(user, view());

        assertThat(streams.openStreams(user)).isEqualTo(1);
        assertThat(created.getFirst().completed).isTrue();
        assertThat(created.get(1).payloads).hasSize(1);
    }

    @Test
    void beyondTheLimitTheOldestTabIsClosed() {
        streams.open(user);
        streams.open(user);
        streams.open(user);

        assertThat(streams.openStreams(user)).isEqualTo(2);
        assertThat(created.getFirst().completed).isTrue();
        assertThat(created.get(2).completed).isFalse();
    }

    @Test
    void heartbeatsKeepIdleStreamsOpen() {
        streams.open(user);

        streams.heartbeat();

        assertThat(created.getFirst().events).containsExactly(":connected\n\n", ":heartbeat\n\n");
    }

    @Test
    void aDeletedAccountLosesItsStreams() {
        streams.open(user);
        streams.open(user);

        streams.disconnect(user);

        assertThat(created).allMatch(e -> e.completed);
        assertThat(streams.openStreams(user)).isZero();
    }

    private static NotificationView view() {
        return new NotificationView(UUID.randomUUID(), "MATCH", "Hot match", "Fit 90", "/postings/1", null,
                Instant.parse("2026-12-16T10:00:00Z"), null);
    }
}
