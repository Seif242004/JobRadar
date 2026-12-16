package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.Conversation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository {

    Conversation save(Conversation conversation);

    Optional<Conversation> findByIdAndUserId(UUID id, UUID userId);

    /**
     * One page of the user's conversations, most recently updated first. {@code afterUpdatedAt} and
     * {@code afterId} are the sort key of the last row of the previous page (both null for the first page).
     */
    List<Conversation> page(UUID userId, Instant afterUpdatedAt, UUID afterId, int limit);

    void delete(Conversation conversation);

    /** Deletes the user's conversations; messages, runs and steps go with them (foreign keys cascade). */
    int deleteByUserId(UUID userId);
}
