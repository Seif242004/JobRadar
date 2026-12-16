package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.application.port.MessageRepository;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.MessageRole;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaMessageRepository implements MessageRepository {

    private final SpringDataMessages jpa;

    JpaMessageRepository(SpringDataMessages jpa) {
        this.jpa = jpa;
    }

    @Override
    public Message save(Message message) {
        return jpa.save(message);
    }

    @Override
    public List<Message> saveAll(Iterable<Message> messages) {
        return jpa.saveAll(messages);
    }

    @Override
    public List<Message> findByConversation(UUID conversationId) {
        return jpa.findByConversationIdOrderByCreatedAtAscIdAsc(conversationId);
    }

    @Override
    public long countUserMessagesSince(UUID userId, Instant since) {
        return jpa.countByUserAndRoleSince(userId, MessageRole.USER, since);
    }
}
