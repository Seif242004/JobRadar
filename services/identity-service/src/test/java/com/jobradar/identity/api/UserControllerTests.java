package com.jobradar.identity.api;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.identity.application.AccountService;
import com.jobradar.identity.application.IdentityProblems;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Role;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(UserController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class UserControllerTests {

    private static final UUID ID = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final Instant CREATED = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AccountService accounts;

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(ID.toString()).claim("roles", List.of("USER")));
    }

    private static AppUser seif(String name) {
        return AppUser.register(ID, "seif@example.com", "hash", name, Set.of(Role.USER), CREATED);
    }

    @Test
    void returnsTheCallersAccount() throws Exception {
        given(accounts.get(ID)).willReturn(seif("Seif"));

        mvc.perform(get("/users/me").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ID.toString()))
                .andExpect(jsonPath("$.email").value("seif@example.com"))
                .andExpect(jsonPath("$.displayName").value("Seif"))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/users/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void aServiceTokenIsNotAUser() throws Exception {
        mvc.perform(get("/users/me").with(jwt().jwt(j -> j.subject("matching-service").claim("scope", "internal"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aDeletedAccountIs404() throws Exception {
        given(accounts.get(ID)).willThrow(IdentityProblems.accountNotFound());
        mvc.perform(get("/users/me").with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/account-not-found"));
    }

    @Test
    void renamesWithAMergePatch() throws Exception {
        given(accounts.rename(ID, "Seif Tamer")).willReturn(seif("Seif Tamer"));

        mvc.perform(patch("/users/me").with(user()).contentType("application/merge-patch+json")
                        .content("{\"displayName\": \"Seif Tamer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Seif Tamer"));
    }

    @Test
    void anEmptyPatchChangesNothing() throws Exception {
        given(accounts.get(ID)).willReturn(seif("Seif"));
        mvc.perform(patch("/users/me").with(user()).contentType("application/json").content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Seif"));
        then(accounts).should().get(ID);
    }

    @Test
    void rejectsABlankName() throws Exception {
        mvc.perform(patch("/users/me").with(user()).contentType("application/json").content("{\"displayName\": \"   \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletesTheAccount() throws Exception {
        mvc.perform(delete("/users/me").with(user())).andExpect(status().isNoContent());
        then(accounts).should().delete(ID);
    }
}
