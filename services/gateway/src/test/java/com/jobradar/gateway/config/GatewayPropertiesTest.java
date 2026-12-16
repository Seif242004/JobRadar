package com.jobradar.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.net.URI;
import org.junit.jupiter.api.Test;

class GatewayPropertiesTest {

    private static final GatewayProperties.Services SERVICES = new GatewayProperties.Services(null, null, null,
            null, null, null, null, null, null);

    @Test
    void defaultsTheRateLimitsAndOrigins() {
        GatewayProperties properties = new GatewayProperties(SERVICES, URI.create("http://identity/jwks"), null,
                null, null);

        assertThat(properties.allowedOrigins()).isEmpty();
        assertThat(properties.rateLimit().user()).isEqualTo(new GatewayProperties.Bucket(20, 40, 1));
        assertThat(properties.rateLimit().auth()).isEqualTo(new GatewayProperties.Bucket(1, 30, 3));
    }

    @Test
    void requiresTheServicesAndTheJwks() {
        assertThatNullPointerException().isThrownBy(() -> new GatewayProperties(null, URI.create("http://x"), null,
                null, null));
        assertThatNullPointerException().isThrownBy(() -> new GatewayProperties(SERVICES, null, null, null, null));
    }

    @Test
    void rejectsBucketsThatCanNeverAllowARequest() {
        assertThatIllegalArgumentException().isThrownBy(() -> new GatewayProperties.Bucket(0, 10, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new GatewayProperties.Bucket(1, 2, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new GatewayProperties.Bucket(1, 2, 0));
    }
}
