package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.ColdEmailWriter;
import com.jobradar.tailoring.application.ColdEmailWriter.CompanyInput;
import com.jobradar.tailoring.application.ColdEmailWriter.Draft;
import com.jobradar.tailoring.application.ColdEmailWriter.JobInput;
import com.jobradar.tailoring.application.ColdEmailWriter.Sender;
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
 * An AI draft of a cold e-mail about one job, written from one of the caller's own CVs. Nothing is
 * sent or stored. 503 when no AI model is set up, so the web app writes its own draft.
 */
@RestController
class ColdEmailController {

    private final ColdEmailWriter writer;

    ColdEmailController(ColdEmailWriter writer) {
        this.writer = writer;
    }

    record DraftRequest(@NotNull @Valid JobBody job, @NotNull @Valid SenderBody sender, @Valid CompanyBody company) {}

    record JobBody(@NotBlank @Size(max = 300) String title, @Size(max = 300) String company,
            @Size(max = 20_000) String text) {}

    record SenderBody(@Size(max = 200) String name, @Size(max = 300) String headline, @Size(max = 2_000) String summary,
            @Size(max = 60) List<@NotNull @Size(max = 100) String> skills,
            @Size(max = 12) List<@NotNull @Size(max = 600) String> highlights) {}

    record CompanyBody(@Size(max = 600) String note) {}

    @PostMapping("/cold-email")
    @Operation(summary = "AI draft of a short cold e-mail about one job, from one of your CVs; nothing is sent or stored")
    Draft draft(CurrentUser user, @Valid @RequestBody DraftRequest request) {
        SenderBody s = request.sender();
        Sender sender = new Sender(s.name(), s.headline(), s.summary(), s.skills(), s.highlights());
        JobInput job = new JobInput(request.job().title(), request.job().company(), request.job().text());
        CompanyInput company = new CompanyInput(request.company() == null ? null : request.company().note());
        return writer.write(user.id(), job, sender, company).orElseThrow(() -> ApiException.unavailable("no-ai",
                "No AI model", "No AI model is set up, so the draft comes from the built-in template."));
    }
}
