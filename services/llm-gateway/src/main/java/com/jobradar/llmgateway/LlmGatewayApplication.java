package com.jobradar.llmgateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Provider-agnostic LLM gateway: native adapters, routing, fallback, budgets, usage ledger, cache. See docs/v2/03-services.md. */
@SpringBootApplication
public class LlmGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(LlmGatewayApplication.class, args);
    }
}
