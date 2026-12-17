package com.jobradar.profile.api;

import static com.jobradar.profile.api.SliceSupport.USER;
import static com.jobradar.profile.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.profile.application.CvPdfImportService;
import com.jobradar.profile.application.CvPreferencesService;
import com.jobradar.profile.domain.CvPreferenceInference;
import com.jobradar.profile.application.SeedImportService;
import com.jobradar.profile.application.imports.ProfileSeed;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.starter.web.ApiException;
import java.io.InputStream;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ImportController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ImportControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SeedImportService seeds;

    @MockitoBean
    CvPdfImportService pdfs;

    @MockitoBean
    CvPreferencesService cvPreferences;

    @Test
    void importsTheV1SeedFormat() throws Exception {
        given(seeds.importSeed(eq(USER), any())).willReturn(new SeedImportService.Result(true, 2, 0, 0, true, true));
        byte[] body;
        try (InputStream in = getClass().getResourceAsStream("/seed/profile.example.json")) {
            body = in.readAllBytes();
        }

        mvc.perform(post("/profiles/me/import").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true))
                .andExpect(jsonPath("$.bulletsCreated").value(2));

        ArgumentCaptor<ProfileSeed> seed = ArgumentCaptor.forClass(ProfileSeed.class);
        then(seeds).should().importSeed(eq(USER), seed.capture());
        assertThat(seed.getValue().entries()).hasSize(2);
        assertThat(seed.getValue().cv().name()).isEqualTo("Your Name");
    }

    @Test
    void malformedJsonIsABadRequest() throws Exception {
        mvc.perform(post("/profiles/me/import").with(user()).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadsACvPdf() throws Exception {
        byte[] pdf = "%PDF-1.7 ...".getBytes(StandardCharsets.US_ASCII);
        given(pdfs.importPdf(USER, pdf)).willReturn(new CvPdfImportService.Result(
                List.of(SliceSupport.bullet(UUID.randomUUID(), BulletStatus.DRAFT, BulletSource.PDF_IMPORT)), 0,
                HeaderView.of(HeaderValues.empty()), false, false));
        given(cvPreferences.fillEmpty(USER)).willReturn(new CvPreferencesService.Filled(List.of("roles", "levels"),
                CvPreferenceInference.infer(List.of("Java Spring Boot"), List.of("Expected 2027"),
                        LocalDate.of(2026, 12, 17))));

        mvc.perform(multipart("/profiles/me/import/cv-pdf")
                        .file(new MockMultipartFile("file", "cv.pdf", MediaType.APPLICATION_PDF_VALUE, pdf))
                        .with(user()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.drafts[0].status").value("DRAFT"))
                .andExpect(jsonPath("$.drafts[0].source").value("PDF_IMPORT"))
                .andExpect(jsonPath("$.preferencesFilled[0]").value("roles"))
                .andExpect(jsonPath("$.preferencesFilled[1]").value("levels"));
    }

    @Test
    void anEmptyUploadIsRejectedBeforeParsing() throws Exception {
        mvc.perform(multipart("/profiles/me/import/cv-pdf")
                        .file(new MockMultipartFile("file", "cv.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]))
                        .with(user()))
                .andExpect(status().isBadRequest());
        then(pdfs).should(never()).importPdf(any(), any());
    }

    @Test
    void theFilePartIsRequired() throws Exception {
        mvc.perform(multipart("/profiles/me/import/cv-pdf").with(user())).andExpect(status().isBadRequest());
    }

    @Test
    void serviceRejectionsBecomeProblems() throws Exception {
        given(pdfs.importPdf(eq(USER), any())).willThrow(new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "not-a-pdf", "Not a PDF", "only PDF files can be imported"));
        mvc.perform(multipart("/profiles/me/import/cv-pdf")
                        .file(new MockMultipartFile("file", "cv.png", "image/png", new byte[] {1, 2, 3}))
                        .with(user()))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(post("/profiles/me/import").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
