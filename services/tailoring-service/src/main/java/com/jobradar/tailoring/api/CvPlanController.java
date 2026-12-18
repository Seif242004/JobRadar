package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.CvPlanner;
import com.jobradar.tailoring.application.CvPlanner.CvInput;
import com.jobradar.tailoring.application.CvPlanner.Entry;
import com.jobradar.tailoring.application.CvPlanner.JobInput;
import com.jobradar.tailoring.application.CvPlanner.Plan;
import com.jobradar.tailoring.application.CvPlanner.SkillLine;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * An AI plan for fitting one of the caller's own CVs, which live on their device, to a job. Nothing
 * is stored. 503 when no AI model is set up, so the web app keeps its own rules.
 */
@RestController
class CvPlanController {

    private final CvPlanner planner;

    CvPlanController(CvPlanner planner) {
        this.planner = planner;
    }

    record PlanRequest(@NotNull @Valid JobBody job, @NotNull @Valid CvBody cv) {}

    record JobBody(@NotBlank @Size(max = 300) String title, @Size(max = 300) String company,
            @Size(max = 20_000) String text) {}

    record CvBody(@Size(max = 2_000) String summary, @NotNull @Size(max = CvPlannerLimits.LINES) List<@Valid LineBody> skills,
            @NotNull @Size(max = CvPlannerLimits.ENTRIES) List<@Valid EntryBody> entries) {}

    record LineBody(@NotNull @Size(max = 100) String label,
            @NotNull @Size(max = CvPlannerLimits.ITEMS) List<@NotNull @Size(max = 100) String> items) {}

    record EntryBody(@NotBlank @Size(max = 100) String key, @NotNull @Size(max = 300) String heading,
            @NotNull @Size(max = CvPlannerLimits.BULLETS) List<@NotNull @Size(max = 600) String> bullets) {}

    /** Limits on what one request may send: a one-page CV is far inside them. */
    static final class CvPlannerLimits {
        static final int LINES = 12;
        static final int ITEMS = 40;
        static final int ENTRIES = 20;
        static final int BULLETS = 12;

        private CvPlannerLimits() {}
    }

    @PostMapping("/cv-plan")
    @Operation(summary = "AI plan to fit one of your CVs to a job: skill and bullet order and a summary; nothing is stored")
    Plan plan(CurrentUser user, @Valid @RequestBody PlanRequest request) {
        CvInput cv = new CvInput(request.cv().summary(),
                request.cv().skills().stream().map(l -> new SkillLine(l.label(), List.copyOf(l.items()))).toList(),
                request.cv().entries().stream().map(e -> new Entry(e.key(), e.heading(), List.copyOf(e.bullets())))
                        .toList());
        JobInput job = new JobInput(request.job().title(), request.job().company(), request.job().text());
        return planner.plan(user.id(), cv, job).orElseThrow(() -> ApiException.unavailable("no-ai",
                "No AI model", "No AI model is set up, so the CV is fitted by the built-in rules."));
    }
}
