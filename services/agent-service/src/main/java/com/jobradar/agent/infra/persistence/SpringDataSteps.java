package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.domain.AgentStep;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataSteps extends JpaRepository<AgentStep, UUID> {

    List<AgentStep> findByRunIdOrderByIdxAsc(UUID runId);
}
