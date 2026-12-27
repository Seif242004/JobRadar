package com.jobradar.application.api;

import jakarta.validation.constraints.Size;

/** {@code PUT /applications/{id}/notes}: the user's own notes; blank clears them. */
record NotesRequest(@Size(max = ApiLimits.NOTES) String notes) {}
