package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.PROBLEMS;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.BaseCvService;
import com.jobradar.profile.application.view.BaseCvView;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(BaseCvController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class BaseCvControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    BaseCvService baseCvs;

    @Test
    void createsABaseCvWithOrderedBullets() throws Exception {
        UUID id = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        given(baseCvs.create(USER, "Backend", List.of(b, a))).willReturn(new BaseCvView(id, "Backend", null,
                List.of(b, a)));

        mvc.perform(post("/profiles/me/base-cvs").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Backend\", \"bulletIds\": [\"" + b + "\", \"" + a + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.bulletIds[0]").value(b.toString()));
    }

    @Test
    void needsAName() throws Exception {
        mvc.perform(post("/profiles/me/base-cvs").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\"}"))
                .andExpect(status().isBadRequest());
        then(baseCvs).should(never()).create(any(), any(), any());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me/base-cvs")).andExpect(status().isUnauthorized());
    }

    @Test
    void setsTheBulletOrder() throws Exception {
        UUID id = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        given(baseCvs.setBullets(USER, id, List.of(a))).willReturn(new BaseCvView(id, "Backend", null, List.of(a)));
        mvc.perform(put("/profiles/me/base-cvs/{id}/bullets", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bulletIds\": [\"" + a + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bulletIds.length()").value(1));
    }

    @Test
    void theBulletListIsRequiredWhenSettingTheOrder() throws Exception {
        mvc.perform(put("/profiles/me/base-cvs/{id}/bullets", UUID.randomUUID()).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aDraftBulletCannotBeUsed() throws Exception {
        UUID id = UUID.randomUUID();
        given(baseCvs.setBullets(any(), any(), any())).willThrow(ApiException.conflict("bullet-not-active",
                "Bullet is not active", "only active bullets can be used"));
        mvc.perform(put("/profiles/me/base-cvs/{id}/bullets", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bulletIds\": [\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "bullet-not-active"));
    }

    @Test
    void deletes() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(delete("/profiles/me/base-cvs/{id}", id).with(user())).andExpect(status().isNoContent());
        then(baseCvs).should().delete(USER, id);
    }
}
