package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.tailoring.application.AtsService;
import com.jobradar.tailoring.application.AtsService.AtsComparison;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** How each of the caller's base CVs, unchanged, covers a posting's keywords. */
@RestController
class AtsController {

    private final AtsService ats;

    AtsController(AtsService ats) {
        this.ats = ats;
    }

    @GetMapping("/ats/{postingId}")
    @Operation(summary = "ATS keyword scores of your base CVs for a posting, best first")
    AtsComparison compare(CurrentUser user, @PathVariable UUID postingId) {
        return ats.compare(user.id(), postingId);
    }
}
