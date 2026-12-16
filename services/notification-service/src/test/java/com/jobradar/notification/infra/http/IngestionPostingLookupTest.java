package com.jobradar.notification.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jobradar.notification.ContractFixtures;
import com.jobradar.notification.infra.channel.StubHttpServer;
import com.jobradar.starter.client.BearerTokenInterceptor;
import com.jobradar.starter.client.ServiceTokenProvider;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;

/** Reads ingestion-service's real internal answers (its contract fixture) with the service token. */
class IngestionPostingLookupTest {

    private static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    private StubHttpServer ingestion;
    private IngestionPostingLookup lookup;

    @BeforeEach
    void start() throws Exception {
        ingestion = new StubHttpServer();
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token()).thenReturn("service-token");
        // The builder as the starter configures it: inside a user's request it would forward the user's token.
        var builder = RestClient.builder().requestInterceptor(new BearerTokenInterceptor(Optional.of(provider)));
        lookup = new IngestionPostingLookup(builder, ingestion.uri(""), () -> Optional.of(provider));
    }

    @AfterEach
    void stop() {
        ingestion.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    void onePostingIsReadFromIngestionsAnswerWithTheServiceToken() {
        ingestion.respond(200, ContractFixtures.read("ingestion-service", "internal-posting.json"));
        signInAsAUser();

        var info = lookup.find(POSTING).orElseThrow();

        assertThat(info.title()).isEqualTo("Junior Backend Engineer");
        assertThat(info.companyName()).isEqualTo("Instabug");
        assertThat(info.location()).isEqualTo("Cairo, Egypt");
        var request = ingestion.only();
        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.path()).isEqualTo("/internal/postings/" + POSTING);
        assertThat(request.header("Authorization")).isEqualTo("Bearer service-token");
    }

    @Test
    void aBatchIsReadFromItsItems() {
        ingestion.respond(200, "{\"items\":[" + ContractFixtures.read("ingestion-service", "internal-posting.json")
                + "]}");

        var infos = lookup.findAll(List.of(POSTING));

        assertThat(infos).containsOnlyKeys(POSTING);
        assertThat(infos.get(POSTING).title()).isEqualTo("Junior Backend Engineer");
        var request = ingestion.only();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/internal/postings/batch");
        assertThat(request.bodyText()).isEqualTo("{\"ids\":[\"" + POSTING + "\"]}");
        assertThat(request.header("Authorization")).isEqualTo("Bearer service-token");
    }

    private static void signInAsAUser() {
        Jwt jwt = Jwt.withTokenValue("user-token").header("alg", "none")
                .subject("0193e0a0-0000-7000-8000-000000000001").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
