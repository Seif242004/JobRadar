package com.jobradar.agent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** JobRadar copilot: tool-using agent loop over the LLM gateway, streamed over SSE. See docs/v2/03-services.md. */
@SpringBootApplication
public class AgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }
}
