package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.EmbedCommand;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Body of {@code POST /v1/embeddings}; {@code profile} defaults to {@code embedding}, {@code dimensions} to 1024. */
public record EmbeddingRequestBody(
        @Size(max = 200) String profile,
        UUID userId,
        @Size(max = 64) String purpose,
        @NotEmpty @Size(max = 256) List<@NotBlank @Size(max = 100_000) String> inputs,
        @Min(1) @Max(8192) Integer dimensions) {

    public EmbedCommand toCommand() {
        return new EmbedCommand(profile == null || profile.isBlank() ? "embedding" : profile, userId, purpose, inputs,
                dimensions == null ? EmbedCommand.DEFAULT_DIMENSIONS : dimensions);
    }
}
