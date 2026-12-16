package com.jobradar.ingestion.application;

import com.jobradar.ingestion.domain.Posting;

/** The posting a manual request resolved to, and whether this request created it (201) or found it (200). */
public record ManualPostingResult(Posting posting, boolean created) {}
