package com.jobradar.application.api;

import com.jobradar.contracts.events.ApplicationStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code POST /applications/{id}/status}: the user records what happened ("they replied", "interview"). */
record StatusRequest(@NotNull ApplicationStatus status, @Size(max = ApiLimits.STATUS_NOTE) String note) {}
