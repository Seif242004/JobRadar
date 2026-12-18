package com.jobradar.ingestion.api;

import static com.jobradar.ingestion.api.ApiFixtures.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.ingestion.application.CompanySiteService;
import com.jobradar.ingestion.application.port.CompanySite;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.application.port.PageReadException.Reason;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CompanySiteController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class CompanySiteControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CompanySiteService sites;

    @Test
    void returnsWhatTheSiteSays() throws Exception {
        given(sites.read("https://acme.com")).willReturn(
                new CompanySite("https://acme.com", "Acme", "Clinic software.", List.of("jobs@acme.com")));

        mvc.perform(post("/postings/company-site").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://acme.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Acme"))
                .andExpect(jsonPath("$.description").value("Clinic software."))
                .andExpect(jsonPath("$.contactEmails[0]").value("jobs@acme.com"));
    }

    @Test
    void aSiteThatShutsCrawlersOutIs422AndATokenIsNeeded() throws Exception {
        given(sites.read("https://closed.com")).willThrow(new PageReadException(Reason.ROBOTS_DISALLOWED, "no"));

        mvc.perform(post("/postings/company-site").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://closed.com\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/postings/company-site").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://acme.com\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/postings/company-site").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"\"}"))
                .andExpect(status().isBadRequest());
    }
}
