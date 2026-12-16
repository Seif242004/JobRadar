package com.jobradar.application.api;

import static com.jobradar.application.api.SliceSupport.NOW;
import static com.jobradar.application.api.SliceSupport.USER;
import static com.jobradar.application.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.application.application.GmailLinkService;
import com.jobradar.application.application.view.GmailStatusView;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(GmailController.class)
@TestPropertySource(properties = {SliceSupport.JWKS, SliceSupport.PUBLIC_CALLBACK})
class GmailControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GmailLinkService gmail;

    @Test
    void reportsTheLinkStatus() throws Exception {
        given(gmail.status(USER)).willReturn(new GmailStatusView(true, NOW,
                "https://www.googleapis.com/auth/gmail.send", true, "gmail"));

        mvc.perform(get("/applications/gmail").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linked").value(true))
                .andExpect(jsonPath("$.sender").value("gmail"));
    }

    @Test
    void connectAnswersWithTheConsentUrl() throws Exception {
        given(gmail.connect(USER)).willReturn(URI.create("https://accounts.google.com/o/oauth2/v2/auth?state=s"));

        mvc.perform(get("/applications/gmail/connect").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://accounts.google.com/o/oauth2/v2/auth?state=s"));
    }

    @Test
    void connectIs503WhenGoogleIsNotConfigured() throws Exception {
        given(gmail.connect(USER)).willThrow(ApiException.unavailable("gmail-not-configured", "Gmail not configured",
                "set GOOGLE_CLIENT_ID"));

        mvc.perform(get("/applications/gmail/connect").with(user()))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void theCallbackIsPublicAndRedirectsToTheWebApp() throws Exception {
        given(gmail.callback("state-1", "code-1", null))
                .willReturn(URI.create("http://localhost:5173/settings?gmail=linked"));

        mvc.perform(get("/applications/gmail/callback").param("state", "state-1").param("code", "code-1"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://localhost:5173/settings?gmail=linked"));
    }

    @Test
    void everythingElseNeedsAToken() throws Exception {
        mvc.perform(get("/applications/gmail")).andExpect(status().isUnauthorized());
        mvc.perform(get("/applications/gmail/connect")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/applications/gmail")).andExpect(status().isUnauthorized());
        then(gmail).shouldHaveNoInteractions();
    }

    @Test
    void unlinks() throws Exception {
        mvc.perform(delete("/applications/gmail").with(user())).andExpect(status().isNoContent());
        then(gmail).should().unlink(USER);
    }
}
