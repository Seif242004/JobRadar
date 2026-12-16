package com.jobradar.identity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Invite-only accounts, JWT issuing (RS256, JWKS), refresh-token rotation, service tokens. See docs/v2/03-services.md. */
@SpringBootApplication
public class IdentityApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentityApplication.class, args);
    }
}
