package com.jobradar.profile.api;

import com.jobradar.profile.application.BulletService;
import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.profile.application.SuggestionService;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.profile.application.view.SuggestionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service endpoints (scope {@code internal}, enforced by the starter's security chain).
 * Callers act for a user named in the path; nothing here lets a service change what the user sees
 * without the user's approval: suggestions and drafts both wait for the user.
 */
@RestController
@RequestMapping("/internal/profiles/{userId}")
@Tag(name = "Internal", description = "Profile reads and agent proposals for other services")
class InternalProfileController {

    private final ProfileQueryService queries;
    private final SuggestionService suggestions;
    private final BulletService bullets;

    InternalProfileController(ProfileQueryService queries, SuggestionService suggestions,
            BulletService bullets) {
        this.queries = queries;
        this.suggestions = suggestions;
        this.bullets = bullets;
    }

    @GetMapping
    @Operation(summary = "The profile as matching and tailoring use it: only active bullets")
    public ProfileView get(@PathVariable UUID userId) {
        return queries.forService(userId);
    }

    @PostMapping("/suggestions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Propose CV improvements; each is checked by the no-invention validator")
    public List<SuggestionView> propose(@PathVariable UUID userId, @Valid @RequestBody SuggestionsRequest request) {
        return suggestions.propose(userId, request.items().stream().map(SuggestionsRequest.Item::toInput).toList(),
                request.author());
    }

    @PostMapping("/bullets/drafts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add draft bullets from a CV-building conversation; the user confirms them")
    public List<BulletView> addDrafts(@PathVariable UUID userId, @Valid @RequestBody AgentDraftsRequest request) {
        return bullets.addAgentDrafts(userId, request.bullets().stream().map(BulletRequest::toInput).toList());
    }
}
