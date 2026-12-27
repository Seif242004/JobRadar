package com.jobradar.application.api;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** {@code PUT /applications/{id}/applied-on}: the day the user really applied. */
record AppliedOnRequest(@NotNull LocalDate on) {}
