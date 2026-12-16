package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.RunStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataRuns extends JpaRepository<AgentRun, UUID> {

    Optional<AgentRun> findByIdAndConversationId(UUID id, UUID conversationId);

    List<AgentRun> findByConversationIdAndStatus(UUID conversationId, RunStatus status);
}
