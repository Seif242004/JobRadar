package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.domain.Conversation;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataConversations extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByIdAndUserId(UUID id, UUID userId);

    // A bulk delete: the database cascades to messages, runs and steps (see V1__init.sql).
    @Modifying
    @Query("delete from Conversation c where c.userId = :userId")
    int deleteAllOfUser(@Param("userId") UUID userId);
}
