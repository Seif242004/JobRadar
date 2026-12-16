package com.jobradar.application.api;

import static com.jobradar.application.api.SliceSupport.NOW;
import static com.jobradar.application.api.SliceSupport.PROBLEMS;
import static com.jobradar.application.api.SliceSupport.USER;
import static com.jobradar.application.api.SliceSupport.email;
import static com.jobradar.application.api.SliceSupport.user;
import static com.jobradar.application.api.SliceSupport.web;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.application.application.ApprovalService;
import com.jobradar.application.application.DailyCapReachedException;
import com.jobradar.application.application.IdempotencyService;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.application.view.ApprovalResult;
import com.jobradar.application.application.view.BulkApprovalView;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApprovalController.class)
@Import(IdempotentResponses.class)
@TestPropertySource(properties = SliceSupport.JWKS)
class ApprovalControllerTests {

    private static final Instant RESET = Instant.parse("2026-12-16T22:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ApprovalService approvals;

    @MockitoBean
    IdempotencyService idempotency;

    /** Stands in for the store: the first call with a key runs the action, later ones replay it. */
    private final Map<String, IdempotencyService.Response> stored = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void idempotencyRunsOnce() {
        given(idempotency.once(eq(USER), anyString(), anyString(), any())).willAnswer(call -> stored.computeIfAbsent(
                call.getArgument(1), k -> ((Supplier<IdempotencyService.Response>) call.getArgument(3)).get()));
    }

    @Test
    void approvingAnEmailApplicationAnswersWithTheSentApplication() throws Exception {
        UUID id = UUID.randomUUID();
        given(approvals.approve(USER, id)).willReturn(
                new ApprovalResult(id, ApprovalOutcome.SENT, email(id, ApplicationStatus.SENT), null));

        mvc.perform(post("/applications/{id}/approve", id).with(user()))
                .andExpect(status().isOk())
                // The web app reads the application itself; the outcome sits next to its fields.
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.sendState").value("SENT"))
                .andExpect(jsonPath("$.outcome").value("SENT"));
    }

    @Test
    void approvingAWebApplicationHandsBackTheApplyLink() throws Exception {
        UUID id = UUID.randomUUID();
        given(approvals.approve(USER, id)).willReturn(new ApprovalResult(id, ApprovalOutcome.APPROVED,
                web(id, ApplicationStatus.APPROVED), "apply yourself"));

        mvc.perform(post("/applications/{id}/approve", id).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPROVED"))
                .andExpect(jsonPath("$.applyUrl").value("https://boards.greenhouse.io/acme/jobs/1"));
    }

    @Test
    void theDailyCapIsA409WithTheNumbers() throws Exception {
        UUID id = UUID.randomUUID();
        given(approvals.approve(USER, id)).willThrow(new DailyCapReachedException(10, 10, RESET));

        mvc.perform(post("/applications/{id}/approve", id).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "daily-cap-reached"))
                .andExpect(jsonPath("$.dailyCap").value(10))
                .andExpect(jsonPath("$.approvedToday").value(10))
                .andExpect(jsonPath("$.capResetsAt").value("2026-12-16T22:00:00Z"));
    }

    @Test
    void approvalNeedsAToken() throws Exception {
        mvc.perform(post("/applications/{id}/approve", UUID.randomUUID())).andExpect(status().isUnauthorized());
        then(approvals).shouldHaveNoInteractions();
    }

    @Test
    void anIdempotencyKeyReplaysTheFirstAnswerWithoutApprovingAgain() throws Exception {
        UUID id = UUID.randomUUID();
        given(approvals.approve(USER, id)).willReturn(
                new ApprovalResult(id, ApprovalOutcome.SENT, email(id, ApplicationStatus.SENT), null));

        mvc.perform(post("/applications/{id}/approve", id).with(user()).header("Idempotency-Key", "k-1"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.outcome").value("SENT"));
        mvc.perform(post("/applications/{id}/approve", id).with(user()).header("Idempotency-Key", "k-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.outcome").value("SENT"));

        then(approvals).should(times(1)).approve(USER, id);
    }

    @Test
    void aReusedKeyOnAnotherRequestAndAnOversizedKeyAreRefused() throws Exception {
        given(idempotency.once(eq(USER), eq("k-2"), anyString(), any())).willThrow(ApiException.conflict(
                "idempotency-key-reused", "Idempotency-Key reused", "this key was used for another request"));

        mvc.perform(post("/applications/{id}/approve", UUID.randomUUID()).with(user()).header("Idempotency-Key", "k-2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "idempotency-key-reused"));
        mvc.perform(post("/applications/{id}/approve", UUID.randomUUID()).with(user())
                        .header("Idempotency-Key", "x".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-idempotency-key"));
        then(approvals).shouldHaveNoInteractions();
    }

    @Test
    void bulkApprovalReportsEveryItemAndMarksTheCappedOnesAs409() throws Exception {
        UUID sent = UUID.randomUUID();
        UUID capped = UUID.randomUUID();
        UUID web = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        URI capType = URI.create(PROBLEMS + "daily-cap-reached");
        given(approvals.approveAll(USER, List.of(sent, capped, web, missing))).willReturn(new BulkApprovalView(List.of(
                new ApprovalResult(sent, ApprovalOutcome.SENT, email(sent, ApplicationStatus.SENT), null),
                new ApprovalResult(capped, ApprovalOutcome.CAP_REACHED, email(capped, ApplicationStatus.PROPOSED),
                        "cap reached", capType),
                new ApprovalResult(web, ApprovalOutcome.APPROVED, SliceSupport.web(web, ApplicationStatus.APPROVED),
                        null),
                new ApprovalResult(missing, ApprovalOutcome.NOT_FOUND, null, "not found",
                        URI.create(PROBLEMS + "not-found"))),
                List.of(sent, web), true, 10, 10, RESET));

        mvc.perform(post("/applications/approve").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [\"%s\", \"%s\", \"%s\", \"%s\"]}".formatted(sent, capped, web, missing)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results.length()").value(4))
                .andExpect(jsonPath("$.results[0].status").value(200))
                .andExpect(jsonPath("$.results[0].application.status").value("SENT"))
                .andExpect(jsonPath("$.results[1].outcome").value("CAP_REACHED"))
                .andExpect(jsonPath("$.results[1].status").value(409))
                .andExpect(jsonPath("$.results[1].type").value(PROBLEMS + "daily-cap-reached"))
                .andExpect(jsonPath("$.results[2].application.applyUrl").exists())
                .andExpect(jsonPath("$.results[3].status").value(404))
                .andExpect(jsonPath("$.approved.length()").value(2))
                .andExpect(jsonPath("$.capReached").value(true))
                .andExpect(jsonPath("$.dailyCap").value(10))
                .andExpect(jsonPath("$.capResetsAt").value("2026-12-16T22:00:00Z"));
    }

    @Test
    void theBatchAliasWorksAndTheIdListIsValidated() throws Exception {
        UUID id = UUID.randomUUID();
        given(approvals.approveAll(USER, List.of(id))).willReturn(new BulkApprovalView(List.of(
                new ApprovalResult(id, ApprovalOutcome.UNCHANGED, email(id, ApplicationStatus.SENT), null)),
                List.of(), false, 10, 1, RESET));

        mvc.perform(post("/applications/approve-batch").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [\"" + id + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].outcome").value("UNCHANGED"));

        mvc.perform(post("/applications/approve").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": []}"))
                .andExpect(status().isBadRequest());
        String tooMany = String.join(",", java.util.Collections.nCopies(101, "\"" + UUID.randomUUID() + "\""));
        mvc.perform(post("/applications/approve").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [" + tooMany + "]}"))
                .andExpect(status().isBadRequest());
        then(approvals).should(never()).approveAll(eq(USER), eq(List.of()));
    }

    @Test
    void sendFailuresKeepTheirOwnStatusInTheBulkResult() {
        UUID id = UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThat(BulkApprovalResponse.status(new ApprovalResult(id,
                ApprovalOutcome.SEND_FAILED, null, null)).value()).isEqualTo(502);
        org.assertj.core.api.Assertions.assertThat(BulkApprovalResponse.status(new ApprovalResult(id,
                ApprovalOutcome.SEND_UNCERTAIN, null, null)).value()).isEqualTo(202);
        org.assertj.core.api.Assertions.assertThat(BulkApprovalResponse.status(new ApprovalResult(id,
                ApprovalOutcome.BLOCKED, null, null, URI.create(PROBLEMS + "gmail-not-linked"))).value())
                .isEqualTo(409);
        org.assertj.core.api.Assertions.assertThat(BulkApprovalResponse.status(new ApprovalResult(id,
                ApprovalOutcome.BLOCKED, null, null, URI.create(PROBLEMS + "sender-not-configured"))).value())
                .isEqualTo(503);
        org.assertj.core.api.Assertions.assertThat(NOW).isNotNull();
    }
}
