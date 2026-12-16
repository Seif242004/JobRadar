package com.jobradar.starter.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest
@Import(CurrentUserSliceTests.EchoController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class CurrentUserSliceTests {

    @Autowired
    MockMvc mvc;

    @Test
    void controllersReceiveTheCallerFromTheToken() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/me").with(jwt().jwt(j -> j.subject(id.toString()).claim("roles", List.of("USER")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.roles[0]").value("USER"));
    }

    @Test
    void requestsWithoutATokenAreRejected() throws Exception {
        mvc.perform(get("/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void apiExceptionsBecomeProblemDetails() throws Exception {
        mvc.perform(get("/missing").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/not-found"));
    }

    @Test
    void internalEndpointsNeedTheInternalScope() throws Exception {
        mvc.perform(get("/internal/ping").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/ping").with(jwt().jwt(j -> j.subject("matching-service").claim("scope", "internal"))))
                .andExpect(status().isOk());
    }

    @Test
    void accessDeniedInsideAControllerIsA403Problem() throws Exception {
        mvc.perform(get("/admin-only").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/forbidden"));
    }

    @SpringBootApplication
    static class TestApp {}

    @RestController
    static class EchoController {

        @GetMapping("/me")
        Object me(CurrentUser user) {
            return java.util.Map.of("id", user.id(), "roles", user.roles());
        }

        @GetMapping("/admin-only")
        @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
        String adminOnly() {
            return "secret";
        }

        @GetMapping("/internal/ping")
        String ping() {
            return "pong";
        }

        @GetMapping("/missing")
        Object missing() {
            throw ApiException.notFound("Thing", 42);
        }
    }
}
