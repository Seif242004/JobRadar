package com.jobradar.application.api;

import java.time.Instant;

/** {@code PUT /applications/{id}/interview}: when it is; null when it is off. */
record InterviewRequest(Instant at) {}
