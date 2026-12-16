package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.TrackService;
import com.jobradar.profile.application.view.TrackView;
import com.jobradar.profile.domain.TrackValues;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TrackController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class TrackControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TrackService tracks;

    @Test
    void createsAnActiveTrackByDefault() throws Exception {
        UUID id = UUID.randomUUID();
        UUID cv = UUID.randomUUID();
        TrackValues values = new TrackValues("Backend", List.of("Backend Engineer"), List.of("Java"), cv, true);
        given(tracks.create(USER, values)).willReturn(new TrackView(id, "Backend", List.of("Backend Engineer"),
                List.of("Java"), cv, true));

        mvc.perform(post("/profiles/me/tracks").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Backend", "roles": ["Backend Engineer"], "keywords": ["Java"],
                                 "baseCvId": "%s"}
                                """.formatted(cv)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.baseCvId").value(cv.toString()));
    }

    @Test
    void validatesTheTrack() throws Exception {
        mvc.perform(post("/profiles/me/tracks").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \" \", \"roles\": [\"\"]}"))
                .andExpect(status().isBadRequest());
        then(tracks).should(never()).create(any(), any());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me/tracks")).andExpect(status().isUnauthorized());
    }

    @Test
    void listsAndDeletes() throws Exception {
        UUID id = UUID.randomUUID();
        given(tracks.list(USER)).willReturn(List.of(new TrackView(id, "Data", List.of(), List.of(), null, false)));
        mvc.perform(get("/profiles/me/tracks").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Data"));
        mvc.perform(delete("/profiles/me/tracks/{id}", id).with(user())).andExpect(status().isNoContent());
        then(tracks).should().delete(USER, id);
    }
}
