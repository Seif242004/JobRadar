package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.WatchlistService;
import com.jobradar.profile.application.view.WatchlistView;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(WatchlistController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class WatchlistControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    WatchlistService watchlist;

    @Test
    void followsACompany() throws Exception {
        UUID id = UUID.randomUUID();
        given(watchlist.add(USER, "Acme", "https://acme.example/careers", null))
                .willReturn(new WatchlistView(id, "Acme", "https://acme.example/careers", null));

        mvc.perform(post("/profiles/me/watchlist").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\": \"Acme\", \"careersUrl\": \"https://acme.example/careers\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test
    void theCareersPageMustBeAWebAddress() throws Exception {
        mvc.perform(post("/profiles/me/watchlist").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\": \"Acme\", \"careersUrl\": \"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/profiles/me/watchlist/{id}", UUID.randomUUID()).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        then(watchlist).should(never()).add(any(), any(), any(), any());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me/watchlist")).andExpect(status().isUnauthorized());
    }
}
