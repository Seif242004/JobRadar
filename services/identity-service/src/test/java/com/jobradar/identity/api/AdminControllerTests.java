package com.jobradar.identity.api;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.identity.application.People;
import com.jobradar.identity.application.PeopleService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(AdminController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class AdminControllerTests {

    private static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PeopleService people;

    private static RequestPostProcessor as(String... roles) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("roles", List.of(roles)))
                .authorities(List.of(roles).stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList()
                        .toArray(SimpleGrantedAuthority[]::new));
    }

    @Test
    void anAdminSeesTheOverviewAndThePeople() throws Exception {
        given(people.overview()).willReturn(new People.Overview(3, 2, 1, 4, 98_000_000, 500_000_000, NOW));
        given(people.people("sara")).willReturn(new People.Page(List.of(
                new People.Person(UUID.randomUUID(), "sara@example.com", "Sara", false, NOW, null)), 3));

        mvc.perform(get("/admin/overview").with(as("USER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.people").value(3))
                .andExpect(jsonPath("$.databaseLimitBytes").value(500_000_000));
        mvc.perform(get("/admin/people").param("q", "sara").with(as("USER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].displayName").value("Sara"))
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.total").value(3));
    }

    @Test
    void anyoneElseIsRefused() throws Exception {
        mvc.perform(get("/admin/overview").with(as("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/people").with(as("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/people")).andExpect(status().isUnauthorized());
    }
}
