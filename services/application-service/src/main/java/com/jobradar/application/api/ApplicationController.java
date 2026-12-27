package com.jobradar.application.api;

import com.jobradar.application.application.ApplicationQueryService;
import com.jobradar.application.application.ManualApplyService;
import com.jobradar.application.application.ProposalService;
import com.jobradar.application.application.StatsService;
import com.jobradar.application.application.StatusService;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.StatsView;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The review queue and the tracker: list, propose, edit the note, record outcomes, stats. */
@RestController
@RequestMapping("/applications")
@Tag(name = "Applications", description = "Review queue, tracker and outcome analytics")
class ApplicationController {

    /** The agent sets this when it proposes on the user's token, so the queue can say who suggested it. */
    static final String PROPOSED_BY_HEADER = "X-JobRadar-Proposed-By";

    private final ApplicationQueryService queries;
    private final ProposalService proposals;
    private final StatusService statuses;
    private final StatsService stats;
    private final ManualApplyService manualApply;

    ApplicationController(ApplicationQueryService queries, ProposalService proposals, StatusService statuses,
            StatsService stats, ManualApplyService manualApply) {
        this.queries = queries;
        this.proposals = proposals;
        this.statuses = statuses;
        this.stats = stats;
        this.manualApply = manualApply;
    }

    @GetMapping
    @Operation(summary = "List applications, newest first; ?status=PROPOSED is the review queue, "
            + "?postingId= returns the one for that posting, if any")
    CursorPage<ApplicationView> list(CurrentUser user, @RequestParam(required = false) ApplicationStatus status,
            @RequestParam(required = false) UUID postingId, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        if (postingId != null) {
            return queries.forPosting(user.id(), postingId);
        }
        return queries.list(user.id(), status, cursor, limit);
    }

    @GetMapping("/{id}")
    @Operation(summary = "One application with its full history and follow-ups")
    ApplicationDetailResponse get(CurrentUser user, @PathVariable UUID id) {
        return ApplicationDetailResponse.of(queries.get(user.id(), id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Propose an application; it waits in the review queue and sends nothing")
    ApplicationView propose(CurrentUser user, @Valid @RequestBody ProposeRequest request,
            @RequestHeader(name = PROPOSED_BY_HEADER, required = false) String proposedBy) {
        ProposedBy by = "agent".equalsIgnoreCase(proposedBy) ? ProposedBy.AGENT : ProposedBy.USER;
        return proposals.propose(user.id(), request.toCommand(), by);
    }

    @PostMapping("/applied")
    @Operation(summary = "Record that the user applied on the site: creates or moves the application to "
            + "APPLIED_MANUALLY and schedules the follow-up; repeating it changes nothing")
    ResponseEntity<ApplicationView> applied(CurrentUser user, @Valid @RequestBody AppliedRequest request) {
        ManualApplyService.Recorded recorded = manualApply.recordApplied(user.id(), request.postingId(), request.note());
        return ResponseEntity.status(recorded.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(recorded.application());
    }

    @PatchMapping(path = "/{id}", consumes = {"application/merge-patch+json", "application/json"})
    @Operation(summary = "Edit the cover note while the application is PROPOSED")
    ApplicationView edit(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CoverNotePatch patch) {
        return statuses.editCoverNote(user.id(), id, patch.coverNote());
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Record an outcome or a manual application (approval has its own endpoint)")
    ApplicationView changeStatus(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody StatusRequest request) {
        return statuses.change(user.id(), id, request.status(), request.note());
    }

    @PostMapping("/{id}/undo")
    @Operation(summary = "Take back the last change the user made; approvals and sent emails cannot be taken back")
    ApplicationView undo(CurrentUser user, @PathVariable UUID id) {
        return statuses.undo(user.id(), id);
    }

    @PutMapping("/{id}/notes")
    @Operation(summary = "Write the user's own notes, at any stage; blank clears them")
    ApplicationView notes(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody NotesRequest request) {
        return statuses.writeNotes(user.id(), id, request.notes());
    }

    @PutMapping("/{id}/applied-on")
    @Operation(summary = "Correct the day the user applied on the site; the statistics and the reminder follow")
    ApplicationView appliedOn(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody AppliedOnRequest request) {
        return statuses.appliedOn(user.id(), id, request.on());
    }

    @PutMapping("/{id}/interview")
    @Operation(summary = "Write down when the interview is; null clears it")
    ApplicationView interview(CurrentUser user, @PathVariable UUID id, @RequestBody InterviewRequest request) {
        return statuses.planInterview(user.id(), id, request.at());
    }

    @PostMapping("/{id}/skip")
    @Operation(summary = "Pass on a proposal: it becomes WITHDRAWN with the note 'skipped'")
    ApplicationView skip(CurrentUser user, @PathVariable UUID id) {
        return statuses.skip(user.id(), id);
    }

    @GetMapping("/stats")
    @Operation(summary = "Today's cap, weekly funnel and outcome analytics")
    StatsView stats(CurrentUser user) {
        return stats.stats(user.id());
    }
}
