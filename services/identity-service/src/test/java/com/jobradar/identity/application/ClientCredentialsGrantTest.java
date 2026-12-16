package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.identity.application.ClientCredentialsGrant.Outcome;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.support.TestIdentity;
import com.nimbusds.jwt.SignedJWT;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class ClientCredentialsGrantTest {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final TestIdentity identity = TestIdentity.create();
    private final ServiceClientRegistry registry = new ServiceClientRegistry(TestIdentity.properties(false, List.of(
            new IdentityProperties.ServiceClient("matching-service", "matching-secret", null, null),
            new IdentityProperties.ServiceClient("agent-service", null, encoder.encode("agent-secret"), null),
            new IdentityProperties.ServiceClient("disabled-service", "", null, null))), encoder);
    private final ClientCredentialsGrant grant = new ClientCredentialsGrant(registry, identity.issuer);

    @Test
    void issuesAnInternalTokenToAKnownClient() throws Exception {
        Outcome outcome = grant.grant("client_credentials", "matching-service", "matching-secret", "internal");
        assertThat(outcome).isInstanceOfSatisfying(Outcome.Granted.class, granted -> {
            assertThat(granted.scopes()).containsExactly("internal");
            assertThat(granted.token().expiresInSeconds()).isEqualTo(600);
        });
        var claims = SignedJWT.parse(((Outcome.Granted) outcome).token().value()).getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo("matching-service");
        assertThat(claims.getStringClaim("scope")).isEqualTo("internal");
    }

    @Test
    void acceptsPreHashedSecretsAndDefaultsTheScope() {
        assertThat(grant.grant("client_credentials", "agent-service", "agent-secret", null))
                .isInstanceOf(Outcome.Granted.class);
    }

    @Test
    void clientsWithoutASecretAreDisabled() {
        assertThat(registry.clientIds()).containsExactly("matching-service", "agent-service");
        assertThat(grant.grant("client_credentials", "disabled-service", "", null))
                .isEqualTo(new Outcome.Rejected(ClientCredentialsGrant.Error.INVALID_CLIENT, "client authentication failed"));
    }

    @Test
    void rejectsWrongSecretsUnknownClientsGrantTypesAndScopes() {
        assertThat(rejection(grant.grant("client_credentials", "matching-service", "wrong", null)))
                .isEqualTo(ClientCredentialsGrant.Error.INVALID_CLIENT);
        assertThat(rejection(grant.grant("client_credentials", "nobody", "x", null)))
                .isEqualTo(ClientCredentialsGrant.Error.INVALID_CLIENT);
        assertThat(rejection(grant.grant("password", "matching-service", "matching-secret", null)))
                .isEqualTo(ClientCredentialsGrant.Error.UNSUPPORTED_GRANT_TYPE);
        assertThat(rejection(grant.grant(null, "matching-service", "matching-secret", null)))
                .isEqualTo(ClientCredentialsGrant.Error.INVALID_REQUEST);
        assertThat(rejection(grant.grant("client_credentials", "matching-service", "matching-secret", "internal admin")))
                .isEqualTo(ClientCredentialsGrant.Error.INVALID_SCOPE);
    }

    private static ClientCredentialsGrant.Error rejection(Outcome outcome) {
        return ((Outcome.Rejected) outcome).error();
    }
}
