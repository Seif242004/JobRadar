package com.jobradar.application.api;

import jakarta.validation.constraints.Size;

/** {@code PATCH /applications/{id}}: the only editable field, and only while the application is PROPOSED. */
record CoverNotePatch(@Size(max = ApiLimits.COVER_NOTE) String coverNote) {}
