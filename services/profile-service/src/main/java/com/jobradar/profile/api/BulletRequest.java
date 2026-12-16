package com.jobradar.profile.api;

import com.jobradar.profile.application.BulletInput;
import com.jobradar.profile.domain.BulletSection;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** A bullet. Leave {@code tags}, {@code skills} or {@code metrics} out to have them derived from the text. */
public record BulletRequest(
        @NotNull BulletSection section,
        @Size(max = 200) String group,
        @NotBlank @Size(max = 1000) String text,
        @Size(max = 30) List<@NotBlank @Size(max = 60) String> tags,
        @Size(max = 30) List<@NotBlank @Size(max = 60) String> skills,
        @Size(max = 20) List<@NotBlank @Size(max = 30) String> metrics,
        @Min(1) @Max(5) Integer priority) {

    BulletInput toInput() {
        return new BulletInput(section, group, text, tags, skills, metrics, priority);
    }
}
