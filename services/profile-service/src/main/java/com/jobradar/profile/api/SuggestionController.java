package com.jobradar.profile.api;

import com.jobradar.profile.application.SuggestionService;
import com.jobradar.profile.application.view.SuggestionView;
import com.jobradar.profile.domain.SuggestionStatus;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/me/suggestions")
@Tag(name = "Suggestions", description = "CV improvements proposed by the agent, decided by the user")
class SuggestionController {

    private final SuggestionService suggestions;

    SuggestionController(SuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    @GetMapping
    public List<SuggestionView> list(CurrentUser user, @RequestParam(required = false) SuggestionStatus status) {
        return suggestions.list(user.id(), status);
    }

    @PostMapping("/{id}/accept")
    @Operation(summary = "Apply a suggestion; flagged ones need {\"acknowledgeFlags\": true}")
    public SuggestionService.Accepted accept(CurrentUser user, @PathVariable UUID id,
            @RequestBody(required = false) AcceptSuggestionRequest request) {
        return suggestions.accept(user.id(), id, request != null && request.acknowledgeFlags());
    }

    @PostMapping("/{id}/reject")
    public SuggestionView reject(CurrentUser user, @PathVariable UUID id) {
        return suggestions.reject(user.id(), id);
    }
}
