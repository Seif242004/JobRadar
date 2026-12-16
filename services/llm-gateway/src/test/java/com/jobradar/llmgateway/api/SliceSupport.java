package com.jobradar.llmgateway.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Shared tokens and beans for the controller slices. */
final class SliceSupport {

    static final UUID USER_ID = UUID.fromString("0193e0a0-0000-7000-8000-000000000042");

    private SliceSupport() {}

    /** A service token: subject is a service name, scope {@code internal}. */
    static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("agent-service").claim("scope", "internal"))
                .authorities(new SimpleGrantedAuthority("SCOPE_internal"));
    }

    /** An end-user token without the internal scope. */
    static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(USER_ID.toString()).claim("roles", List.of("USER")))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @TestConfiguration
    static class StreamExecutor {
        /** Runs stream work on the calling thread, so a slice sees the whole event stream deterministically. */
        @Bean("llmStreamExecutor")
        ExecutorService llmStreamExecutor() {
            return new AbstractExecutorService() {
                private volatile boolean shutdown;

                @Override
                public void execute(Runnable command) {
                    command.run();
                }

                @Override
                public void shutdown() {
                    shutdown = true;
                }

                @Override
                public List<Runnable> shutdownNow() {
                    shutdown = true;
                    return List.of();
                }

                @Override
                public boolean isShutdown() {
                    return shutdown;
                }

                @Override
                public boolean isTerminated() {
                    return shutdown;
                }

                @Override
                public boolean awaitTermination(long timeout, TimeUnit unit) {
                    return true;
                }
            };
        }
    }
}
