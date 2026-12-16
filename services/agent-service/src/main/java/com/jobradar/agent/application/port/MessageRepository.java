package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.Message;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MessageRepository {

    Message save(Message message);

    List<Message> saveAll(Iterable<Message> messages);

    /** Oldest first, as the conversation happened. */
    List<Message> findByConversation(UUID conversationId);

    /** User messages the user sent across all conversations since {@code since}, for the hourly limit. */
    long countUserMessagesSince(UUID userId, Instant since);
}
