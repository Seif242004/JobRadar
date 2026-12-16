package com.jobradar.notification.api;

import static com.jobradar.notification.api.SliceSupport.NOW;
import static com.jobradar.notification.api.SliceSupport.PROBLEMS;
import static com.jobradar.notification.api.SliceSupport.USER;
import static com.jobradar.notification.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.notification.application.ChannelService;
import com.jobradar.notification.application.NewChannel;
import com.jobradar.notification.application.view.ChannelView;
import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ChannelController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ChannelControllerTests {

    static final UUID ID = UUID.randomUUID();
    static final ChannelView NTFY = new ChannelView(ID, ChannelKind.NTFY, "sara-jobs", true, null, NOW);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ChannelService channels;

    @Test
    void listsTheChannels() throws Exception {
        given(channels.list(USER)).willReturn(List.of(NTFY));

        mvc.perform(get("/channels").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("NTFY"))
                .andExpect(jsonPath("$[0].target").value("sara-jobs"))
                .andExpect(jsonPath("$[0].enabled").value(true));
    }

    @Test
    void addsAChannelEnabledByDefault() throws Exception {
        given(channels.add(USER, new NewChannel(ChannelKind.NTFY, "sara-jobs", true, null, null))).willReturn(NTFY);

        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"NTFY\", \"target\": \"sara-jobs\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(ID.toString()));
    }

    @Test
    void addsABrowserWithItsKeys() throws Exception {
        NewChannel expected = new NewChannel(ChannelKind.WEB_PUSH, "https://fcm.googleapis.com/fcm/send/x", true,
                "BKey", "authSecret");
        given(channels.add(USER, expected)).willReturn(new ChannelView(ID, ChannelKind.WEB_PUSH, "fcm.googleapis.com",
                true, null, NOW));

        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"kind": "WEB_PUSH", "target": "https://fcm.googleapis.com/fcm/send/x",
                         "keys": {"p256dh": "BKey", "auth": "authSecret"}}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.target").value("fcm.googleapis.com"));
    }

    @Test
    void needsAKindAndATarget() throws Exception {
        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"NTFY\", \"target\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("target"));
        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\": \"sara-jobs\"}"))
                .andExpect(status().isBadRequest());

        then(channels).should(never()).add(any(), any());
    }

    @Test
    void anInvalidTopicIsABadRequest() throws Exception {
        given(channels.add(any(), any())).willThrow(new IllegalArgumentException("an ntfy topic is 1 to 64 letters"));

        mvc.perform(post("/channels").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"NTFY\", \"target\": \"no spaces\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-request"));
    }

    @Test
    void updatesTheSwitch() throws Exception {
        given(channels.update(USER, ID, "sara-jobs", false))
                .willReturn(new ChannelView(ID, ChannelKind.NTFY, "sara-jobs", false, null, NOW));

        mvc.perform(put("/channels/{id}", ID).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"NTFY\", \"target\": \"sara-jobs\", \"enabled\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void deletes() throws Exception {
        mvc.perform(delete("/channels/{id}", ID).with(user())).andExpect(status().isNoContent());

        then(channels).should().delete(USER, ID);
    }

    @Test
    void testsAChannel() throws Exception {
        mvc.perform(post("/channels/{id}/test", ID).with(user())).andExpect(status().isAccepted());

        then(channels).should().test(USER, ID);
    }

    @Test
    void aFailedTestSaysWhy() throws Exception {
        willThrow(new ApiException(HttpStatus.BAD_GATEWAY, "channel-test-failed", "The test message did not arrive",
                "ntfy answered HTTP 500")).given(channels).test(USER, ID);

        mvc.perform(post("/channels/{id}/test", ID).with(user()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "channel-test-failed"));
    }

    @Test
    void theVapidKeyForBrowsers() throws Exception {
        given(channels.webPushPublicKey()).willReturn(Optional.of("BPublic"));

        mvc.perform(get("/channels/web-push/key").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicKey").value("BPublic"));
    }

    @Test
    void noVapidKeyMeansWebPushIsOff() throws Exception {
        given(channels.webPushPublicKey()).willReturn(Optional.empty());

        mvc.perform(get("/channels/web-push/key").with(user()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "web-push-disabled"));
    }
}
