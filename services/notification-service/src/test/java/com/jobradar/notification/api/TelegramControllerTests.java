package com.jobradar.notification.api;

import static com.jobradar.notification.api.SliceSupport.NOW;
import static com.jobradar.notification.api.SliceSupport.USER;
import static com.jobradar.notification.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.notification.application.NotificationSettings;
import com.jobradar.notification.application.TelegramBindingService;
import com.jobradar.notification.application.view.TelegramBindingView;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TelegramController.class)
@Import(TelegramControllerTests.Settings.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class TelegramControllerTests {

    static final String SECRET = "webhook-secret-for-tests";
    static final String UPDATE = """
            {"update_id": 77, "message": {"message_id": 1, "chat": {"id": 424242, "type": "private"},
             "text": "/start abcdefgh12345678"}}""";

    @TestConfiguration
    static class Settings {
        @Bean
        NotificationSettings notificationSettings() {
            return new NotificationSettings(null, null, null, null, null, null, null,
                    new NotificationSettings.Telegram("123:token", "JobRadarBot", null, false, null, SECRET), null, null);
        }
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TelegramBindingService bindings;

    @Test
    void startsABinding() throws Exception {
        given(bindings.start(USER)).willReturn(new TelegramBindingView("abcdefgh12345678",
                "https://t.me/JobRadarBot?start=abcdefgh12345678", "PENDING", NOW.plusSeconds(900), null));

        mvc.perform(post("/channels/telegram/bind").with(user()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.link").value("https://t.me/JobRadarBot?start=abcdefgh12345678"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void reportsTheBindingStatus() throws Exception {
        UUID channel = UUID.randomUUID();
        given(bindings.status(USER, "abcdefgh12345678")).willReturn(new TelegramBindingView("abcdefgh12345678",
                "https://t.me/JobRadarBot?start=abcdefgh12345678", "BOUND", NOW, channel));

        mvc.perform(get("/channels/telegram/bind/{code}", "abcdefgh12345678").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channelId").value(channel.toString()));
    }

    @Test
    void theWebhookTakesTelegramsUpdateWithoutAUserToken() throws Exception {
        mvc.perform(post("/channels/telegram/webhook").header(TelegramController.SECRET_HEADER, SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isOk());

        then(bindings).should().onMessage(424242L, "/start abcdefgh12345678");
    }

    @Test
    void theWebhookRefusesCallersWithoutTheSecret() throws Exception {
        mvc.perform(post("/channels/telegram/webhook").contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isForbidden());
        mvc.perform(post("/channels/telegram/webhook").header(TelegramController.SECRET_HEADER, "guess")
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isForbidden());

        then(bindings).should(never()).onMessage(anyLong(), anyString());
    }

    @Test
    void updatesThatAreNotTextMessagesAreAcknowledged() throws Exception {
        mvc.perform(post("/channels/telegram/webhook").header(TelegramController.SECRET_HEADER, SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"update_id\": 78, \"my_chat_member\": {}}"))
                .andExpect(status().isOk());

        then(bindings).should(never()).onMessage(anyLong(), anyString());
    }

    @Test
    void bindingNeedsAToken() throws Exception {
        mvc.perform(post("/channels/telegram/bind")).andExpect(status().isUnauthorized());
    }
}
