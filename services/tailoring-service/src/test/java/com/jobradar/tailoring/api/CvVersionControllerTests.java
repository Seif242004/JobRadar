package com.jobradar.tailoring.api;

import static com.jobradar.tailoring.api.ApiFixtures.USER;
import static com.jobradar.tailoring.api.ApiFixtures.VERSION;
import static com.jobradar.tailoring.api.ApiFixtures.user;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.CvVersionQueries;
import com.jobradar.tailoring.application.OnDemandTailoring;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CvVersionController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class CvVersionControllerTests {

    private static final String BODY = "{\"postingId\":\"" + Fixtures.POSTING + "\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    OnDemandTailoring tailoring;

    @MockitoBean
    CvVersionQueries queries;

    @Test
    void aFinishedRunIs201WithTheReadyVersion() throws Exception {
        given(tailoring.tailor(USER, "k1", Fixtures.POSTING, null))
                .willReturn(new OnDemandTailoring.Result(ApiFixtures.ready(), true, false));

        mvc.perform(post("/cv-versions").with(user()).header("Idempotency-Key", "k1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/cv-versions/" + VERSION))
                .andExpect(jsonPath("$.id").value(VERSION.toString()))
                .andExpect(jsonPath("$.postingId").value(Fixtures.POSTING.toString()))
                .andExpect(jsonPath("$.baseCvId").value(Fixtures.BACKEND_CV.toString()))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.atsScore").value(78.5))
                .andExpect(jsonPath("$.matchedKeywords[0]").value("Java"))
                .andExpect(jsonPath("$.missingKeywords[0]").value("Kubernetes"))
                .andExpect(jsonPath("$.pdfUrl").value("/api/cv/" + VERSION + "/pdf"))
                .andExpect(jsonPath("$.pageCount").value(1))
                .andExpect(jsonPath("$.selectionMethod").value("LLM"))
                .andExpect(jsonPath("$.trigger").value("ON_DEMAND"))
                .andExpect(jsonPath("$.postingTitle").value("Backend Engineering Intern"))
                .andExpect(jsonPath("$.companyName").value("Initech"))
                // Internal details stay internal.
                .andExpect(jsonPath("$.pdfKey").doesNotExist())
                .andExpect(jsonPath("$.userId").doesNotExist())
                .andExpect(jsonPath("$.model").doesNotExist());
    }

    @Test
    void aRunStillGoingIs202WithAPendingVersionAndNoPdf() throws Exception {
        given(tailoring.tailor(any(), any(), any(), any()))
                .willReturn(new OnDemandTailoring.Result(ApiFixtures.pending(), false, false));

        mvc.perform(post("/cv-versions").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postingId\":\"" + Fixtures.POSTING + "\",\"baseCvId\":\"" + Fixtures.BACKEND_CV
                                + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.pdfUrl").doesNotExist());

        then(tailoring).should().tailor(USER, null, Fixtures.POSTING, Fixtures.BACKEND_CV);
    }

    @Test
    void aReplayIs200() throws Exception {
        given(tailoring.tailor(any(), any(), any(), any()))
                .willReturn(new OnDemandTailoring.Result(ApiFixtures.ready(), true, true));

        mvc.perform(post("/cv-versions").with(user()).header("Idempotency-Key", "k1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void thePostingIsRequiredAndKeysAreBounded() throws Exception {
        mvc.perform(post("/cv-versions").with(user()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/cv-versions").with(user()).header("Idempotency-Key", "x".repeat(201))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());
        then(tailoring).shouldHaveNoInteractions();
    }

    @Test
    void errorsFromTailoringAreProblemDetails() throws Exception {
        given(tailoring.tailor(any(), any(), any(), any())).willThrow(new ApiException(
                HttpStatus.UNPROCESSABLE_CONTENT, "no-confirmed-bullets", "No confirmed bullets", "confirm one"));

        mvc.perform(post("/cv-versions").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(endsWith("no-confirmed-bullets")));
    }

    @Test
    void listsTheCallersVersionsWithACursor() throws Exception {
        given(queries.list(USER, Fixtures.POSTING, "c1", 20))
                .willReturn(CursorPage.of(List.of(ApiFixtures.ready()), "c2"));

        mvc.perform(get("/cv-versions").with(user()).param("postingId", Fixtures.POSTING.toString())
                        .param("cursor", "c1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(VERSION.toString()))
                .andExpect(jsonPath("$.nextCursor").value("c2"));
    }

    @Test
    void theListLimitIsClamped() throws Exception {
        given(queries.list(any(), any(), any(), anyInt())).willReturn(CursorPage.of(List.of(), null));
        mvc.perform(get("/cv-versions").with(user()).param("limit", "1000")).andExpect(status().isOk());
        then(queries).should().list(USER, null, null, 100);
    }

    @Test
    void getsOneVersionOr404() throws Exception {
        given(queries.get(USER, VERSION)).willReturn(ApiFixtures.ready());
        given(queries.get(USER, Fixtures.POSTING)).willThrow(ApiException.notFound("CV version", Fixtures.POSTING));

        mvc.perform(get("/cv-versions/{id}", VERSION).with(user())).andExpect(status().isOk())
                .andExpect(jsonPath("$.headline").value("Computer engineering student"));
        mvc.perform(get("/cv-versions/{id}", Fixtures.POSTING).with(user())).andExpect(status().isNotFound());
    }

    @Test
    void servesThePdfPrivatelyAndInline() throws Exception {
        given(queries.pdf(USER, VERSION)).willReturn(new CvVersionQueries.Pdf(ApiFixtures.ready(),
                new ByteArrayInputStream("%PDF-1.7".getBytes())));

        mvc.perform(get("/cv-versions/{id}/pdf", VERSION).with(user()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Content-Disposition",
                        "inline; filename=\"cv-initech-" + VERSION + ".pdf\""))
                .andExpect(content().bytes("%PDF-1.7".getBytes()));
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/cv-versions")).andExpect(status().isUnauthorized());
        mvc.perform(post("/cv-versions").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        Mockito.verifyNoInteractions(tailoring, queries);
    }
}
