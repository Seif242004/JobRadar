package com.jobradar.agent.application;

import com.jobradar.agent.application.port.ConversationRepository;
import com.jobradar.starter.events.IdempotentConsumer;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases a deleted user's conversations (and with them, through the foreign keys, their messages, runs
 * and step traces). Idempotent: identity-service re-publishes deletions for a week, so a redelivery is a
 * no-op, and the processed-event marker commits or rolls back with the deletion.
 */
@Service
public class UserDataEraser {

    private static final Logger log = LoggerFactory.getLogger(UserDataEraser.class);

    private final ConversationRepository conversations;
    private final IdempotentConsumer idempotency;

    public UserDataEraser(ConversationRepository conversations, IdempotentConsumer idempotency) {
        this.conversations = conversations;
        this.idempotency = idempotency;
    }

    @Transactional
    public void onUserDeleted(UUID eventId, UUID userId) {
        if (!idempotency.firstDelivery(eventId)) {
            log.debug("Skipping duplicate user.deleted {}", eventId);
            return;
        }
        int deleted = conversations.deleteByUserId(userId);
        log.info("Erased {} conversations of deleted user {}", deleted, userId);
    }
}
