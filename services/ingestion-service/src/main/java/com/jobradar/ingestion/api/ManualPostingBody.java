package com.jobradar.ingestion.api;

import jakarta.validation.constraints.Size;

/**
 * {@code POST /postings/manual}: either {@code url}, or {@code text} with optional hints.
 */
public record ManualPostingBody(
        @Size(max = 2048) String url,
        @Size(max = 50_000) String text,
        @Size(max = 200) String companyName,
        @Size(max = 300) String title,
        @Size(max = 2048) String applyUrl) {}
