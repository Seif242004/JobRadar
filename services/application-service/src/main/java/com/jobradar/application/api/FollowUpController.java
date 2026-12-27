package com.jobradar.application.api;

import com.jobradar.application.application.ApplicationQueryService;
import com.jobradar.application.application.FollowUpService;
import com.jobradar.application.application.view.DueFollowUpView;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Follow-up reminders for applications still waiting for an answer. */
@RestController
@RequestMapping("/applications/follow-ups")
@Tag(name = "Follow-ups", description = "Reminders a week after sending; ghosted is suggested, never automatic")
class FollowUpController {

    private final ApplicationQueryService queries;
    private final FollowUpService followUps;

    FollowUpController(ApplicationQueryService queries, FollowUpService followUps) {
        this.queries = queries;
        this.followUps = followUps;
    }

    @GetMapping("/due")
    @Operation(summary = "Follow-ups that are due now, with a GHOSTED suggestion once the ghost period passed")
    List<DueFollowUpView> due(CurrentUser user) {
        return queries.dueFollowUps(user.id());
    }

    @PostMapping("/{id}/snooze")
    @Operation(summary = "Remind again in some days")
    FollowUpView snooze(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody SnoozeRequest request) {
        return followUps.snooze(user.id(), id, request.days());
    }

    @PostMapping("/{id}/done")
    @Operation(summary = "Mark a follow-up as done (the user followed up)")
    FollowUpView done(CurrentUser user, @PathVariable UUID id) {
        return followUps.complete(user.id(), id);
    }
}
