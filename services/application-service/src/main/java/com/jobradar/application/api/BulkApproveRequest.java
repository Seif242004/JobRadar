package com.jobradar.application.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** {@code POST /applications/approve}: the review-queue items the user ticked, approved in this order. */
record BulkApproveRequest(@NotEmpty @Size(max = ApiLimits.BULK_IDS) List<@NotNull UUID> ids) {}
