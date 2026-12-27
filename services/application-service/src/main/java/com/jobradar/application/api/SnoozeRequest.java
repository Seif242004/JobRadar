package com.jobradar.application.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** {@code POST /applications/follow-ups/{id}/snooze}: in how many days to remind again. */
record SnoozeRequest(@Min(1) @Max(30) int days) {}
