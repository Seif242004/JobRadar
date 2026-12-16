package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.EmbeddingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Text embeddings fitted to the caller's vector size. Service tokens only (scope internal). */
@RestController
@RequestMapping("/v1/embeddings")
@Tag(name = "embeddings")
class EmbeddingController {

    private final EmbeddingService embeddings;

    public EmbeddingController(EmbeddingService embeddings) {
        this.embeddings = embeddings;
    }

    @PostMapping
    @Operation(summary = "Embed texts; vectors always have exactly the requested dimensions, L2-normalised")
    public EmbeddingResponseBody embed(@Valid @RequestBody EmbeddingRequestBody body) {
        return EmbeddingResponseBody.from(embeddings.embed(body.toCommand()));
    }
}
