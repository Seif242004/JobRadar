package com.jobradar.application.application.port;

import java.util.UUID;

/** Serialises one user's approvals inside the current transaction, so the daily-cap count cannot race. */
public interface UserLocks {

    void lockApprovals(UUID userId);
}
