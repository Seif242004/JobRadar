package com.jobradar.agent.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jobradar.agent.application.AgentSettings;
import com.jobradar.agent.config.AgentConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** What every controller slice needs: a signed-in user and the beans the agent configuration would add. */
final class SliceSupport {

    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final String PROBLEMS = "https://jobradar.dev/problems/";

    private SliceSupport() {}

    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AgentBeans {

        @Bean(name = AgentConfiguration.AGENT_EXECUTOR, destroyMethod = "shutdownNow")
        ExecutorService agentExecutor() {
            return new DelegatingSecurityContextExecutorService(Executors.newVirtualThreadPerTaskExecutor());
        }

        @Bean
        AgentSettings agentSettings() {
            return AgentSettings.defaults();
        }
    }
}
