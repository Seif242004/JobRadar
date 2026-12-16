package com.jobradar.llmgateway.infra.messaging;

import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.llmgateway.application.UserErasureService;
import com.jobradar.starter.events.EventEnvelopeReader;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Erases a user's LLM usage when identity publishes {@code user.deleted}. Other user events are ignored. */
@Component
public class UserEventsListener {

    private final EventEnvelopeReader reader;
    private final UserErasureService erasure;

    public UserEventsListener(EventEnvelopeReader reader, UserErasureService erasure) {
        this.reader = reader;
        this.erasure = erasure;
    }

    @KafkaListener(topics = Topics.USER)
    public void onUserEvent(String value) {
        reader.read(value).ifPresent(envelope -> {
            if (envelope.data() instanceof UserDeleted deleted) {
                erasure.erase(envelope.eventId(), deleted.userId());
            }
        });
    }
}
