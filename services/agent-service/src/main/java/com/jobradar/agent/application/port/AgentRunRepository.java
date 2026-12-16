package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.AgentRun;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRunRepository {

    AgentRun save(AgentRun run);

    Optional<AgentRun> findById(UUID id);

    Optional<AgentRun> findByIdAndConversationId(UUID id, UUID conversationId);

    List<AgentRun> findRunning(UUID conversationId);
}
