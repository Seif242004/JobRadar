package com.jobradar.application.api;

import static com.jobradar.application.api.SliceSupport.NOW;
import static com.jobradar.application.api.SliceSupport.PROBLEMS;
import static com.jobradar.application.api.SliceSupport.USER;
import static com.jobradar.application.api.SliceSupport.email;
import static com.jobradar.application.api.SliceSupport.user;
import static com.jobradar.application.api.SliceSupport.web;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.application.application.ApplicationQueryService;
import com.jobradar.application.application.ProposalCommand;
import com.jobradar.application.application.ManualApplyService;
import com.jobradar.application.application.ProposalService;
import com.jobradar.application.application.StatsService;
import com.jobradar.application.application.StatusService;
import com.jobradar.application.application.view.ApplicationDetailView;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.application.view.HistoryView;
import com.jobradar.application.application.view.StatsView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.application.domain.stats.WeekBucket;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApplicationController.class)
@TestPropertySource(properties = SliceSupport.JWKS)
class ApplicationControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ApplicationQueryService queries;

    @MockitoBean
    ProposalService proposals;

    @MockitoBean
    StatusService statuses;

    @MockitoBean
    StatsService stats;

    @MockitoBean
    ManualApplyService manualApply;

    @Test
    void listsTheReviewQueueWithACursor() throws Exception {
        UUID id = UUID.randomUUID();
        given(queries.list(USER, ApplicationStatus.PROPOSED, "abc", 20))
                .willReturn(CursorPage.of(List.of(email(id, ApplicationStatus.PROPOSED)), "next"));

        mvc.perform(get("/applications").param("status", "PROPOSED").param("cursor", "abc").param("limit", "20")
                        .with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PROPOSED"))
                .andExpect(jsonPath("$.items[0].channel").value("EMAIL"))
                .andExpect(jsonPath("$.items[0].postingTitle").value("Backend Engineer"))
                .andExpect(jsonPath("$.nextCursor").value("next"));
    }

    @Test
    void anUnknownStatusIsABadRequest() throws Exception {
        mvc.perform(get("/applications").param("status", "SHIPPED").with(user()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void takesBackAChangeAndKeepsNotesAndTheInterviewTime() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.undo(USER, id)).willReturn(web(id, ApplicationStatus.APPLIED_MANUALLY));
        given(statuses.writeNotes(USER, id, "Ask about the team")).willReturn(web(id, ApplicationStatus.SENT));
        given(statuses.planInterview(USER, id, NOW)).willReturn(web(id, ApplicationStatus.INTERVIEW));

        mvc.perform(post("/applications/{id}/undo", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED_MANUALLY"));
        mvc.perform(put("/applications/{id}/notes", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\": \"Ask about the team\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notes").value("Ask about the team"));
        mvc.perform(put("/applications/{id}/interview", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\": \"" + NOW + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.interviewAt").value(NOW.toString()));
        mvc.perform(put("/applications/{id}/notes", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\": \"" + "x".repeat(4001) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/applications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/applications").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void showsOneApplicationWithItsHistoryAndFollowUps() throws Exception {
        UUID id = UUID.randomUUID();
        given(queries.get(USER, id)).willReturn(new ApplicationDetailView(email(id, ApplicationStatus.SENT),
                List.of(new HistoryView(null, ApplicationStatus.PROPOSED, Actor.SYSTEM, "cv.tailored", NOW),
                        new HistoryView(ApplicationStatus.PROPOSED, ApplicationStatus.SENT, Actor.USER, null, NOW)),
                List.of(new FollowUpView(UUID.randomUUID(), id, NOW.plusSeconds(7 * 86_400), FollowUpStatus.SCHEDULED)),
                false));

        mvc.perform(get("/applications/{id}", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[1].to").value("SENT"))
                .andExpect(jsonPath("$.followUps[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.ghostSuggested").value(false));
    }

    @Test
    void anotherUsersApplicationIsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        given(queries.get(USER, id)).willThrow(ApiException.notFound("application", id));

        mvc.perform(get("/applications/{id}", id).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "not-found"));
    }

    @Test
    void proposesAndMarksAgentProposals() throws Exception {
        UUID postingId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        given(proposals.propose(eq(USER), any(), any())).willReturn(web(id, ApplicationStatus.PROPOSED));

        mvc.perform(post("/applications").with(user()).header("X-JobRadar-Proposed-By", "agent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postingId\": \"" + postingId + "\", \"coverNote\": \"Hello\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.applyUrl").value("https://boards.greenhouse.io/acme/jobs/1"));

        then(proposals).should().propose(USER, new ProposalCommand(postingId, null, null, "Hello"), ProposedBy.AGENT);
    }

    @Test
    void appliedOnTheSiteIsCreatedOnceAndOkAfterThat() throws Exception {
        UUID postingId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        given(manualApply.recordApplied(USER, postingId, null))
                .willReturn(new ManualApplyService.Recorded(web(id, ApplicationStatus.APPLIED_MANUALLY), true))
                .willReturn(new ManualApplyService.Recorded(web(id, ApplicationStatus.APPLIED_MANUALLY), false));
        String body = "{\"postingId\": \"" + postingId + "\"}";

        mvc.perform(post("/applications/applied").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPLIED_MANUALLY"));
        mvc.perform(post("/applications/applied").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));
        mvc.perform(post("/applications/applied").with(user()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listsTheApplicationForOnePosting() throws Exception {
        UUID postingId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        given(queries.forPosting(USER, postingId))
                .willReturn(CursorPage.of(List.of(web(id, ApplicationStatus.APPLIED_MANUALLY)), null));

        mvc.perform(get("/applications").param("postingId", postingId.toString()).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()));
        then(queries).should(never()).list(any(), any(), any(), any());
    }

    @Test
    void aProposalNeedsAPostingAndAShortNote() throws Exception {
        mvc.perform(post("/applications").with(user()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/applications").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postingId\": \"" + UUID.randomUUID() + "\", \"coverNote\": \"" + "x".repeat(5001)
                                + "\"}"))
                .andExpect(status().isBadRequest());
        then(proposals).should(never()).propose(any(), any(), any());
    }

    @Test
    void aSecondProposalForThePostingRacingTheFirstIsAConflict() throws Exception {
        given(proposals.propose(eq(USER), any(), any())).willThrow(new DataIntegrityViolationException("uq"));

        mvc.perform(post("/applications").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postingId\": \"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "application-exists"));
    }

    @Test
    void editsTheCoverNoteWithMergePatch() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.editCoverNote(USER, id, "Updated")).willReturn(email(id, ApplicationStatus.PROPOSED));

        mvc.perform(patch("/applications/{id}", id).with(user()).contentType("application/merge-patch+json")
                        .content("{\"coverNote\": \"Updated\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/applications/{id}", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coverNote\": \"Updated\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentEditsAreAConflict() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.editCoverNote(USER, id, "x")).willThrow(new OptimisticLockingFailureException("v"));

        mvc.perform(patch("/applications/{id}", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coverNote\": \"x\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "concurrent-update"));
    }

    @Test
    void recordsAnOutcome() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.change(USER, id, ApplicationStatus.INTERVIEW, "Tuesday"))
                .willReturn(email(id, ApplicationStatus.INTERVIEW));

        mvc.perform(post("/applications/{id}/status", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"INTERVIEW\", \"note\": \"Tuesday\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INTERVIEW"));
    }

    @Test
    void anIllegalTransitionIsAConflict() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.change(USER, id, ApplicationStatus.SENT, null)).willThrow(
                ApiException.conflict("invalid-transition", "Invalid status change", "use the approve endpoint"));

        mvc.perform(post("/applications/{id}/status", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"SENT\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-transition"));
        mvc.perform(post("/applications/{id}/status", id).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void skipsAProposal() throws Exception {
        UUID id = UUID.randomUUID();
        given(statuses.skip(USER, id)).willReturn(email(id, ApplicationStatus.WITHDRAWN));

        mvc.perform(post("/applications/{id}/skip", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void stats() throws Exception {
        given(stats.stats(USER)).willReturn(new StatsView(10, 3, NOW, List.of(new WeekBucket(LocalDate.of(2026, 12,
                14), 5, 1)), 0.2, 1, Map.of(ApplicationStatus.SENT, 4L), 5, 1, 0.2, 21, List.of(), List.of()));

        mvc.perform(get("/applications/stats").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyCap").value(10))
                .andExpect(jsonPath("$.approvedToday").value(3))
                .andExpect(jsonPath("$.weekly[0].weekStart").value("2026-12-14"))
                .andExpect(jsonPath("$.responseRate").value(0.2))
                .andExpect(jsonPath("$.interviewsWithin21Days").value(1))
                .andExpect(jsonPath("$.byStatus.SENT").value(4));
    }
}
