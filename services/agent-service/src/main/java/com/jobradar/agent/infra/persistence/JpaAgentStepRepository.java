package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.application.port.AgentStepRepository;
import com.jobradar.agent.domain.AgentStep;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaAgentStepRepository implements AgentStepRepository {

    private final SpringDataSteps jpa;

    JpaAgentStepRepository(SpringDataSteps jpa) {
        this.jpa = jpa;
    }

    @Override
    public AgentStep save(AgentStep step) {
        return jpa.save(step);
    }

    @Override
    public List<AgentStep> findByRun(UUID runId) {
        return jpa.findByRunIdOrderByIdxAsc(runId);
    }
}
