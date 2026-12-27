package com.jobradar.application.api;

import static com.jobradar.application.api.SliceSupport.NOW;
import static com.jobradar.application.api.SliceSupport.USER;
import static com.jobradar.application.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.application.application.ApplicationQueryService;
import com.jobradar.application.application.FollowUpService;
import com.jobradar.application.application.view.DueFollowUpView;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.contracts.events.ApplicationStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(FollowUpController.class)
@TestPropertySource(properties = SliceSupport.JWKS)
class FollowUpControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ApplicationQueryService queries;

    @MockitoBean
    FollowUpService followUps;

    @Test
    void listsDueFollowUpsWithTheGhostedSuggestion() throws Exception {
        UUID applicationId = UUID.randomUUID();
        given(queries.dueFollowUps(USER)).willReturn(List.of(new DueFollowUpView(UUID.randomUUID(), applicationId,
                UUID.randomUUID(), "Backend Engineer", "Acme", ApplicationStatus.SENT, NOW.minusSeconds(22 * 86_400),
                NOW.minusSeconds(15 * 86_400), 22, true, ApplicationStatus.GHOSTED)));

        mvc.perform(get("/applications/follow-ups/due").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].applicationId").value(applicationId.toString()))
                .andExpect(jsonPath("$[0].daysSinceSent").value(22))
                .andExpect(jsonPath("$[0].ghostSuggested").value(true))
                .andExpect(jsonPath("$[0].suggestedStatus").value("GHOSTED"));
    }

    @Test
    void marksOneDone() throws Exception {
        UUID id = UUID.randomUUID();
        given(followUps.complete(USER, id)).willReturn(new FollowUpView(id, UUID.randomUUID(), NOW,
                FollowUpStatus.DONE));

        mvc.perform(post("/applications/follow-ups/{id}/done", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));
    }

    @Test
    void putsOneOffForSomeDays() throws Exception {
        UUID id = UUID.randomUUID();
        given(followUps.snooze(USER, id, 3)).willReturn(new FollowUpView(id, UUID.randomUUID(), NOW,
                FollowUpStatus.SCHEDULED));

        mvc.perform(post("/applications/follow-ups/{id}/snooze", id).with(user())
                        .contentType("application/json").content("{\"days\": 3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));
        mvc.perform(post("/applications/follow-ups/{id}/snooze", id).with(user())
                        .contentType("application/json").content("{\"days\": 0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/applications/follow-ups/due")).andExpect(status().isUnauthorized());
    }
}
