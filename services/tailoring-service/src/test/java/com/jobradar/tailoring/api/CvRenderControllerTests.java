package com.jobradar.tailoring.api;

import static com.jobradar.tailoring.api.ApiFixtures.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.LinesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CvRenderController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class CvRenderControllerTests {

    static final String BODY = """
            {"name": "Sam Student", "headline": "",
             "contacts": [{"text": "sam@example.com", "url": "mailto:sam@example.com"},
                          {"text": "site", "url": "javascript:alert(1)"}],
             "sections": [
               {"kind": "lines", "title": "Summary", "lines": ["Backend student."]},
               {"kind": "entries", "title": "Experience",
                "entries": [{"title": "Intern, Acme", "dates": "2025", "subtitle": "", "bullets": ["Built an API."]}]},
               {"kind": "skills", "title": "Skills", "rows": ["Languages: Java, Python"]}],
             "filename": "Sam Student - Acme.pdf"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PdfRenderer renderer;

    @Test
    void rendersTheCvItIsSentAsAnAttachment() throws Exception {
        byte[] pdf = "%PDF-1.7 test".getBytes();
        given(renderer.render(any())).willReturn(new RenderedPdf(pdf, 1, "pdfbox"));

        mvc.perform(post("/cv-render").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Sam Student - Acme.pdf\""))
                .andExpect(content().bytes(pdf));

        ArgumentCaptor<CvDocument> sent = ArgumentCaptor.forClass(CvDocument.class);
        verify(renderer).render(sent.capture());
        CvDocument doc = sent.getValue();
        assertThat(doc.name()).isEqualTo("Sam Student");
        assertThat(doc.headline()).isNull();
        assertThat(doc.contacts().get(0).url()).isEqualTo("mailto:sam@example.com");
        assertThat(doc.contacts().get(1).url()).as("only web and mail links are kept").isNull();
        assertThat(doc.sections()).hasSize(3);
        assertThat(doc.sections().get(0)).isInstanceOf(LinesSection.class);
        assertThat(doc.sections().get(1)).isInstanceOfSatisfying(EntriesSection.class,
                s -> assertThat(s.entries().get(0).subtitle()).isNull());
        assertThat(doc.sections().get(2)).isInstanceOf(SkillsSection.class);
    }

    @Test
    void anUnknownSectionKindIs400AndATokenIsNeeded() throws Exception {
        mvc.perform(post("/cv-render").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("\"kind\": \"skills\"", "\"kind\": \"photo\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/cv-render").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verify(renderer, never()).render(any());
    }

    @Test
    void keepsTheFileNamePlain() {
        assertThat(CvRenderController.filename(null)).isEqualTo("CV.pdf");
        assertThat(CvRenderController.filename("  ")).isEqualTo("CV.pdf");
        assertThat(CvRenderController.filename("Sam: Acme/Cairo.PDF")).isEqualTo("Sam AcmeCairo.pdf");
        assertThat(CvRenderController.filename("a".repeat(150))).hasSize(104);
    }
}
