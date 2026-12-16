package com.jobradar.agent.application.port;

import com.jobradar.agent.domain.AgentStep;
import java.util.List;
import java.util.UUID;

public interface AgentStepRepository {

    AgentStep save(AgentStep step);

    List<AgentStep> findByRun(UUID runId);
}
