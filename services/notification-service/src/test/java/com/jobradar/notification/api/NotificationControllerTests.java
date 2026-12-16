package com.jobradar.notification.api;

import static com.jobradar.notification.api.SliceSupport.NOW;
import static com.jobradar.notification.api.SliceSupport.PROBLEMS;
import static com.jobradar.notification.api.SliceSupport.USER;
import static com.jobradar.notification.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.notification.application.NotificationQueryService;
import com.jobradar.notification.application.view.NotificationPage;
import com.jobradar.notification.application.view.NotificationView;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@WebMvcTest(NotificationController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class NotificationControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    NotificationQueryService notifications;

    @MockitoBean
    NotificationStreams streams;

    @Test
    void listsTheNewestFirstWithTheUnreadCount() throws Exception {
        UUID id = UUID.randomUUID();
        UUID posting = UUID.randomUUID();
        given(notifications.page(USER, true, "abc", 10)).willReturn(new NotificationPage(List.of(
                new NotificationView(id, "APPLY_NOW", "Apply now: Backend Intern at Acme", "Fit 91", "/postings/" + posting,
                        posting, NOW, null)), "next", 3));

        mvc.perform(get("/notifications").with(user()).param("unreadOnly", "true").param("cursor", "abc")
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()))
                .andExpect(jsonPath("$.items[0].kind").value("APPLY_NOW"))
                .andExpect(jsonPath("$.items[0].deepLink").value("/postings/" + posting))
                .andExpect(jsonPath("$.items[0].sentAt").value("2026-12-16T10:00:00Z"))
                .andExpect(jsonPath("$.nextCursor").value("next"))
                .andExpect(jsonPath("$.unreadCount").value(3));
    }

    @Test
    void theUnreadCount() throws Exception {
        given(notifications.unreadCount(USER)).willReturn(4L);

        mvc.perform(get("/notifications/unread-count").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(4));
    }

    @Test
    void marksOneRead() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(post("/notifications/{id}/read", id).with(user())).andExpect(status().isNoContent());

        then(notifications).should().markRead(USER, id);
    }

    @Test
    void someoneElsesNotificationIsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ApiException.notFound("Notification", id)).given(notifications).markRead(USER, id);

        mvc.perform(post("/notifications/{id}/read", id).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
    }

    @Test
    void marksAllRead() throws Exception {
        mvc.perform(post("/notifications/read-all").with(user())).andExpect(status().isNoContent());

        then(notifications).should().markAllRead(USER);
    }

    @Test
    void opensAnEventStream() throws Exception {
        given(streams.open(USER)).willReturn(new SseEmitter());

        mvc.perform(get("/notifications/stream").with(user()).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted());

        then(streams).should().open(USER);
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/notifications/stream")).andExpect(status().isUnauthorized());
    }
}
