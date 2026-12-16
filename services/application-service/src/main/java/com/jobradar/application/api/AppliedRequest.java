package com.jobradar.application.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** {@code POST /applications/applied}: the posting the user applied to on the site, and an optional note. */
record AppliedRequest(@NotNull UUID postingId, @Size(max = ApiLimits.STATUS_NOTE) String note) {}
