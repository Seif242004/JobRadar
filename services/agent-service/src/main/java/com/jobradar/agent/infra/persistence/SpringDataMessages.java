package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.MessageRole;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataMessages extends JpaRepository<Message, UUID> {

    // UUIDv7 IDs sort by creation time, which orders messages written in the same millisecond.
    List<Message> findByConversationIdOrderByCreatedAtAscIdAsc(UUID conversationId);

    @Query("""
            select count(m) from Message m, Conversation c
            where m.conversationId = c.id and c.userId = :userId and m.role = :role and m.createdAt >= :since""")
    long countByUserAndRoleSince(@Param("userId") UUID userId, @Param("role") MessageRole role,
            @Param("since") Instant since);
}
