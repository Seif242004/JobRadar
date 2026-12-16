package com.jobradar.profile.api;

import com.jobradar.profile.application.SuggestionInput;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.SuggestionAuthor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Suggestions from the agent; {@code createdBy} defaults to AGENT. */
public record SuggestionsRequest(
        @NotEmpty @Size(max = 50) List<@Valid Item> items,
        SuggestionAuthor createdBy) {

    /** @param bulletId null to propose a new bullet, which then needs a section */
    public record Item(
            UUID bulletId,
            BulletSection section,
            @Size(max = 200) String group,
            @NotBlank @Size(max = 1000) String proposedText,
            @Size(max = 1000) String rationale) {

        SuggestionInput toInput() {
            return new SuggestionInput(bulletId, section, group, proposedText, rationale);
        }
    }

    SuggestionAuthor author() {
        return createdBy == null ? SuggestionAuthor.AGENT : createdBy;
    }
}
