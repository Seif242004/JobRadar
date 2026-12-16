package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.application.port.AgentRunRepository;
import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.RunStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaAgentRunRepository implements AgentRunRepository {

    private final SpringDataRuns jpa;

    JpaAgentRunRepository(SpringDataRuns jpa) {
        this.jpa = jpa;
    }

    @Override
    public AgentRun save(AgentRun run) {
        return jpa.save(run);
    }

    @Override
    public Optional<AgentRun> findById(UUID id) {
        return jpa.findById(id);
    }

    @Override
    public Optional<AgentRun> findByIdAndConversationId(UUID id, UUID conversationId) {
        return jpa.findByIdAndConversationId(id, conversationId);
    }

    @Override
    public List<AgentRun> findRunning(UUID conversationId) {
        return jpa.findByConversationIdAndStatus(conversationId, RunStatus.RUNNING);
    }
}
