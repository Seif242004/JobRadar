package com.jobradar.identity.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** Makes sure a usable signing key exists before the service takes traffic. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SigningKeyInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SigningKeyInitializer.class);

    private final SigningKeyRotation rotation;

    public SigningKeyInitializer(SigningKeyRotation rotation) {
        this.rotation = rotation;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            rotation.ensureUsableActiveKey();
        } catch (DataIntegrityViolationException e) {
            // Another instance created the first key at the same moment (one-active-key index); use theirs.
            log.info("another instance created the signing key concurrently; re-checking");
            rotation.ensureUsableActiveKey();
        }
    }
}
