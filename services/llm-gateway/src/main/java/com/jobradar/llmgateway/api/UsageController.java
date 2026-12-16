package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.UsageQueryService;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own LLM usage; takes the end user's token (reached as {@code /api/llm/usage} via the gateway). */
@RestController
@Tag(name = "usage")
class UsageController {

    private final UsageQueryService usage;

    public UsageController(UsageQueryService usage) {
        this.usage = usage;
    }

    @GetMapping("/v1/usage")
    @Operation(summary = "My usage by day, provider and purpose, today's spend and my caps")
    public UsageQueryService.UsageReport usage(CurrentUser user, @RequestParam(defaultValue = "30") int days) {
        return usage.report(user.id(), days);
    }
}
