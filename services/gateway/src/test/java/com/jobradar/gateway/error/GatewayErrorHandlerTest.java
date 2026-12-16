package com.jobradar.gateway.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class GatewayErrorHandlerTest {

    @Test
    void mapsUnreachableServicesTo503() {
        var problem = GatewayErrorHandler.classify(new IllegalStateException("wrapped",
                new ConnectException("Connection refused: /10.0.0.5:8086")));

        assertThat(problem.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(problem.detail()).doesNotContain("10.0.0.5");
    }

    @Test
    void mapsTimeoutsTo504() {
        assertThat(GatewayErrorHandler.classify(new TimeoutException()).status()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test
    void keepsResponseStatusExceptions() {
        var problem = GatewayErrorHandler.classify(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "use POST"));

        assertThat(problem.status()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(problem.slug()).isEqualTo("method-not-allowed");
        assertThat(problem.detail()).isEqualTo("use POST");
    }

    @Test
    void hidesEverythingElseBehind500() {
        var problem = GatewayErrorHandler.classify(new IllegalArgumentException("secret internals"));

        assertThat(problem.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(problem.detail()).doesNotContain("secret");
    }
}
