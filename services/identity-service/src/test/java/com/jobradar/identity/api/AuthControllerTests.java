package com.jobradar.identity.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.identity.application.AuthService;
import com.jobradar.identity.config.PublicEndpointTokenConfig;
import com.jobradar.identity.application.IdentityProblems;
import com.jobradar.identity.application.LoginThrottledException;
import com.jobradar.identity.application.RegisterCommand;
import com.jobradar.identity.application.TokenPair;
import com.jobradar.identity.domain.InviteNotRedeemableException;
import com.jobradar.identity.domain.WeakPasswordException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
@Import(PublicEndpointTokenConfig.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class AuthControllerTests {

    private static final TokenPair TOKENS = new TokenPair("access.jwt", "refresh-secret", 900);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AuthService auth;

    @Test
    void registerIsPublicAndReturnsTokens() throws Exception {
        given(auth.register(any())).willReturn(TOKENS);

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"inviteCode": "ABCD-EFGH-JKMN-PQRS", "email": "seif@example.com",
                         "password": "correct horse battery", "displayName": "Seif"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accessToken").value("access.jwt"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-secret"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));
        then(auth).should().register(new RegisterCommand("ABCD-EFGH-JKMN-PQRS", "seif@example.com",
                "correct horse battery", "Seif"));
    }

    @Test
    void registerValidatesTheBody() throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "not-an-email", "password": "", "displayName": "Seif"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/validation-failed"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void aWeakPasswordIsAProblemListingTheRules() throws Exception {
        given(auth.register(any())).willThrow(new WeakPasswordException(List.of("must be at least 10 characters")));

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"inviteCode": "X", "email": "a@example.com", "password": "short", "displayName": "A"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/weak-password"))
                .andExpect(jsonPath("$.errors[0]").value("must be at least 10 characters"));
    }

    @Test
    void aBadInviteSaysWhy() throws Exception {
        given(auth.register(any())).willThrow(new InviteNotRedeemableException(InviteNotRedeemableException.Reason.EXPIRED));

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"inviteCode": "X", "email": "a@example.com", "password": "long enough pw", "displayName": "A"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/invalid-invite"))
                .andExpect(jsonPath("$.reason").value("expired"));
    }

    @Test
    void loginPassesTheClientIp() throws Exception {
        given(auth.login(eq("seif@example.com"), eq("correct horse battery"), anyString())).willReturn(TOKENS);

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "seif@example.com", "password": "correct horse battery"}""")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.9");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access.jwt"));
        then(auth).should().login("seif@example.com", "correct horse battery", "203.0.113.9");
    }

    @Test
    void wrongCredentialsAre401() throws Exception {
        given(auth.login(anyString(), anyString(), anyString())).willThrow(IdentityProblems.invalidCredentials());

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "seif@example.com", "password": "wrong password"}"""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/invalid-credentials"));
    }

    @Test
    void aLockedLoginIs429WithRetryAfter() throws Exception {
        given(auth.login(anyString(), anyString(), anyString())).willThrow(new LoginThrottledException(Duration.ofMinutes(7)));

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "seif@example.com", "password": "whatever pw"}"""))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "420"))
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/too-many-login-attempts"));
    }

    @Test
    void refreshRotates() throws Exception {
        given(auth.refresh("old-refresh")).willReturn(TOKENS);

        mvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("""
                        {"refreshToken": "old-refresh"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value("refresh-secret"));
    }

    @Test
    void refreshIgnoresAStaleAccessToken() throws Exception {
        given(auth.refresh("old-refresh")).willReturn(TOKENS);

        mvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer expired.or.garbage")
                        .content("""
                        {"refreshToken": "old-refresh"}"""))
                .andExpect(status().isOk());
    }

    @Test
    void refreshTokenReuseIs401WithItsOwnProblemType() throws Exception {
        given(auth.refresh("replayed")).willThrow(new IdentityProblems.RefreshTokenReusedException());

        mvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("""
                        {"refreshToken": "replayed"}"""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://jobradar.dev/problems/refresh-token-reused"));
    }

    @Test
    void logoutIs204() throws Exception {
        mvc.perform(post("/auth/logout").contentType(MediaType.APPLICATION_JSON).content("""
                        {"refreshToken": "some-token"}"""))
                .andExpect(status().isNoContent());
        then(auth).should().logout("some-token");
    }
}
