package com.jobradar.application.application.view;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The answer to a bulk approval.
 *
 * @param results      one entry per distinct requested id, in request order
 * @param approved     ids that are now approved (sent or not) by this request
 * @param capReached   at least one email application was refused by the daily cap (it is still PROPOSED)
 */
public record BulkApprovalView(List<ApprovalResult> results, List<UUID> approved, boolean capReached,
        int dailyCap, long approvedToday, Instant capResetsAt) {}
