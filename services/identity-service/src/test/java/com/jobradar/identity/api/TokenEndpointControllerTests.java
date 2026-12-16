package com.jobradar.identity.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.identity.application.ClientCredentialsGrant;
import com.jobradar.identity.application.ClientCredentialsGrant.Outcome;
import com.jobradar.identity.application.IssuedToken;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TokenEndpointController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class TokenEndpointControllerTests {

    private static final Outcome GRANTED = new Outcome.Granted(
            new IssuedToken("service.jwt", Instant.parse("2026-12-16T10:10:00Z"), 600), Set.of("internal"));

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ClientCredentialsGrant grant;

    private static String basic(String id, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((id + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void issuesATokenToABasicAuthenticatedClient() throws Exception {
        given(grant.grant("client_credentials", "matching-service", "s3cret", "internal")).willReturn(GRANTED);

        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, basic("matching-service", "s3cret"))
                        .param("grant_type", "client_credentials").param("scope", "internal"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.access_token").value("service.jwt"))
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.expires_in").value(600))
                .andExpect(jsonPath("$.scope").value("internal"));
    }

    @Test
    void basicCredentialsAreFormDecoded() throws Exception {
        given(grant.grant("client_credentials", "svc", "p@ss:word", null)).willReturn(GRANTED);

        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, basic("svc", "p%40ss%3Aword"))
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isOk());
    }

    @Test
    void acceptsFormCredentials() throws Exception {
        given(grant.grant("client_credentials", "matching-service", "s3cret", null)).willReturn(GRANTED);

        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials")
                        .param("client_id", "matching-service").param("client_secret", "s3cret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").value("service.jwt"));
    }

    @Test
    void rejectsTwoAuthenticationMethodsAtOnce() throws Exception {
        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, basic("a", "b"))
                        .param("grant_type", "client_credentials").param("client_id", "a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
        then(grant).should(never()).grant(anyString(), anyString(), anyString(), any());
    }

    @Test
    void aBadClientIs401WithAChallenge() throws Exception {
        given(grant.grant("client_credentials", "svc", "wrong", null)).willReturn(
                new Outcome.Rejected(ClientCredentialsGrant.Error.INVALID_CLIENT, "client authentication failed"));

        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, basic("svc", "wrong"))
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"jobradar\""))
                .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void otherGrantTypesAre400() throws Exception {
        given(grant.grant("password", "svc", "s", null)).willReturn(
                new Outcome.Rejected(ClientCredentialsGrant.Error.UNSUPPORTED_GRANT_TYPE, "only client_credentials"));

        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, basic("svc", "s"))
                        .param("grant_type", "password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("unsupported_grant_type"));
    }

    @Test
    void malformedBasicCredentialsAreRejected() throws Exception {
        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header(HttpHeaders.AUTHORIZATION, "Basic !!!not-base64")
                        .param("grant_type", "client_credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));
        then(grant).should(never()).grant(any(), any(), any(), isNull());
    }
}
