package com.jobradar.application;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Application lifecycle state machine, approvals, daily cap, Gmail send, follow-ups. See docs/v2/03-services.md. */
@SpringBootApplication
public class ApplicationApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApplicationApplication.class, args);
    }
}
