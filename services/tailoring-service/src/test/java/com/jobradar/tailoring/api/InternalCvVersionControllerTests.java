package com.jobradar.tailoring.api;

import static com.jobradar.tailoring.api.ApiFixtures.USER;
import static com.jobradar.tailoring.api.ApiFixtures.VERSION;
import static com.jobradar.tailoring.api.ApiFixtures.service;
import static com.jobradar.tailoring.api.ApiFixtures.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.CvVersionQueries;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InternalCvVersionController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class InternalCvVersionControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CvVersionQueries queries;

    @Test
    void aServiceReadsAnyVersionWithItsOwnerAndStorageKey() throws Exception {
        given(queries.getInternal(VERSION)).willReturn(ApiFixtures.ready());

        mvc.perform(get("/internal/cv-versions/{id}", VERSION).with(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER.toString()))
                .andExpect(jsonPath("$.pdfKey").value("cv/" + USER + "/" + VERSION + ".pdf"))
                .andExpect(jsonPath("$.pdfUrl").value("/internal/cv-versions/" + VERSION + "/pdf"))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void aServiceDownloadsThePdf() throws Exception {
        given(queries.pdfInternal(VERSION)).willReturn(new CvVersionQueries.Pdf(ApiFixtures.ready(),
                new ByteArrayInputStream("%PDF".getBytes())));

        mvc.perform(get("/internal/cv-versions/{id}/pdf", VERSION).with(service()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void aPendingVersionIs409() throws Exception {
        given(queries.pdfInternal(VERSION)).willThrow(ApiException.conflict("cv-not-ready", "CV not ready", "PENDING"));
        mvc.perform(get("/internal/cv-versions/{id}/pdf", VERSION).with(service())).andExpect(status().isConflict());
    }

    @Test
    void aUserTokenCannotReadInternalVersions() throws Exception {
        mvc.perform(get("/internal/cv-versions/{id}", VERSION).with(user())).andExpect(status().isForbidden());
        mvc.perform(get("/internal/cv-versions/{id}/pdf", VERSION).with(user())).andExpect(status().isForbidden());
        mvc.perform(get("/internal/cv-versions/{id}", VERSION)).andExpect(status().isUnauthorized());
        Mockito.verifyNoInteractions(queries);
    }
}
