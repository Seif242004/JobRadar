package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.PROBLEMS;
import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.BulletInput;
import com.jobradar.profile.application.BulletService;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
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

@WebMvcTest(BulletController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class BulletControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    BulletService bullets;

    @Test
    void createsABulletForTheCaller() throws Exception {
        UUID id = UUID.randomUUID();
        given(bullets.create(eq(USER), any())).willReturn(SliceSupport.bullet(id, BulletStatus.ACTIVE,
                BulletSource.MANUAL));

        mvc.perform(post("/profiles/me/bullets").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"section": "EXPERIENCE", "group": "Acme — Backend Intern",
                                 "text": "Built 15+ REST services with Spring Boot."}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.skills[0]").value("Spring Boot"));

        then(bullets).should().create(USER, new BulletInput(BulletSection.EXPERIENCE, "Acme — Backend Intern",
                "Built 15+ REST services with Spring Boot.", null, null, null, null));
    }

    @Test
    void addsTheLinesOfACvAtOnce() throws Exception {
        given(bullets.createAll(eq(USER), any())).willReturn(List.of(
                SliceSupport.bullet(UUID.randomUUID(), BulletStatus.ACTIVE, BulletSource.MANUAL)));

        mvc.perform(post("/profiles/me/bullets/batch").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bullets": [{"section": "PROJECT", "text": "One."},
                                             {"section": "SKILL", "text": "Java"}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(1));
        then(bullets).should().createAll(USER, List.of(BulletInput.of(BulletSection.PROJECT, null, "One."),
                BulletInput.of(BulletSection.SKILL, null, "Java")));

        mvc.perform(post("/profiles/me/bullets/batch").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bullets\": [{\"section\": \"PROJECT\", \"text\": \" \"}]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnInvalidBullet() throws Exception {
        mvc.perform(post("/profiles/me/bullets").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\": \" \", \"priority\": 9}"))
                .andExpect(status().isBadRequest());
        then(bullets).should(never()).create(any(), any());
    }

    @Test
    void rejectsAnUnknownSection() throws Exception {
        mvc.perform(post("/profiles/me/bullets").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\": \"HOBBIES\", \"text\": \"Chess\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/profiles/me/bullets")).andExpect(status().isUnauthorized());
    }

    @Test
    void listsWithFilters() throws Exception {
        given(bullets.list(USER, BulletStatus.DRAFT, null)).willReturn(List.of(
                SliceSupport.bullet(UUID.randomUUID(), BulletStatus.DRAFT, BulletSource.PDF_IMPORT)));
        mvc.perform(get("/profiles/me/bullets").param("status", "DRAFT").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("PDF_IMPORT"));
    }

    @Test
    void confirmsDrafts() throws Exception {
        UUID id = UUID.randomUUID();
        given(bullets.confirmDrafts(USER, List.of(id))).willReturn(List.of(
                SliceSupport.bullet(id, BulletStatus.ACTIVE, BulletSource.PDF_IMPORT)));
        mvc.perform(post("/profiles/me/bullets/confirm").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [\"" + id + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }

    @Test
    void confirmNeedsIds() throws Exception {
        mvc.perform(post("/profiles/me/bullets/confirm").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": []}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reordersAndDiscardsAllDrafts() throws Exception {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        mvc.perform(put("/profiles/me/bullets/order").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [\"" + b + "\", \"" + a + "\"]}"))
                .andExpect(status().isOk());
        then(bullets).should().reorder(USER, List.of(b, a));

        given(bullets.discardDrafts(eq(USER), isNull())).willReturn(3);
        mvc.perform(delete("/profiles/me/bullets/drafts").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discarded").value(3));
    }

    @Test
    void someoneElsesBulletIsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        given(bullets.archive(USER, id)).willThrow(ApiException.notFound("Bullet", id));
        mvc.perform(post("/profiles/me/bullets/{id}/archive", id).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
    }

    @Test
    void deletesWithNoContent() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(delete("/profiles/me/bullets/{id}", id).with(user())).andExpect(status().isNoContent());
        then(bullets).should().delete(USER, id);
    }

    @Test
    void aMalformedIdIsABadRequest() throws Exception {
        mvc.perform(get("/profiles/me/bullets/not-a-uuid").with(user())).andExpect(status().isBadRequest());
    }
}
