package com.jobradar.identity.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.identity.application.InviteService;
import com.jobradar.identity.domain.Invite;
import com.jobradar.starter.web.CursorPage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(InviteController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InviteControllerTests {

    private static final UUID ADMIN = UUID.fromString("0193e0a0-0000-7000-8000-00000000000a");
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    InviteService invites;

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(ADMIN.toString()).claim("roles", List.of("USER", "ADMIN")))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor plainUser() {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("roles", List.of("USER")))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Test
    void anAdminCreatesAnInvite() throws Exception {
        Invite invite = Invite.issue("ABCD-EFGH-JKMN-PQRS", ADMIN, "friend@example.com", NOW, NOW.plus(Duration.ofDays(3)));
        given(invites.create(ADMIN, "friend@example.com", Duration.ofDays(3))).willReturn(invite);

        mvc.perform(post("/invites").with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"friend@example.com\", \"expiresInDays\": 3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("ABCD-EFGH-JKMN-PQRS"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-19T10:00:00Z"));
    }

    @Test
    void theBodyIsOptional() throws Exception {
        given(invites.create(eq(ADMIN), isNull(), isNull()))
                .willReturn(Invite.issue("C", ADMIN, null, NOW, NOW.plus(Duration.ofDays(7))));
        mvc.perform(post("/invites").with(admin())).andExpect(status().isCreated());
    }

    @Test
    void validatesTheValidity() throws Exception {
        mvc.perform(post("/invites").with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiresInDays\": 365}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ordinaryUsersAreForbidden() throws Exception {
        mvc.perform(post("/invites").with(plainUser())).andExpect(status().isForbidden());
        mvc.perform(get("/invites").with(plainUser())).andExpect(status().isForbidden());
        then(invites).should(never()).create(any(), any(), any());
    }

    @Test
    void anonymousCallersAreUnauthorized() throws Exception {
        mvc.perform(get("/invites")).andExpect(status().isUnauthorized());
    }

    @Test
    void anAdminListsInvitesWithTheirStatus() throws Exception {
        Invite pending = Invite.issue("PEND-PEND-PEND-PEND", ADMIN, null, NOW, NOW.plus(Duration.ofDays(7)));
        given(invites.list(null, 20)).willReturn(CursorPage.of(List.of(pending), "next"));
        given(invites.now()).willReturn(NOW);

        mvc.perform(get("/invites").param("limit", "20").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].code").value("PEND-PEND-PEND-PEND"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.nextCursor").value("next"));
    }

    @Test
    void anAdminRevokesAnInvite() throws Exception {
        mvc.perform(delete("/invites/ABCD-EFGH-JKMN-PQRS").with(admin())).andExpect(status().isNoContent());
        then(invites).should().revoke("ABCD-EFGH-JKMN-PQRS");
    }

    @Test
    void aPlainUserCannotRevoke() throws Exception {
        mvc.perform(delete("/invites/ABCD-EFGH-JKMN-PQRS").with(plainUser())).andExpect(status().isForbidden());
        then(invites).should(never()).revoke(any());
    }
}
