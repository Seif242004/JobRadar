package com.jobradar.application.application.view;

import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import java.time.Instant;
import java.util.UUID;

public record FollowUpView(UUID id, UUID applicationId, Instant dueAt, FollowUpStatus status) {

    public static FollowUpView of(FollowUp f) {
        return new FollowUpView(f.id(), f.applicationId(), f.dueAt(), f.status());
    }
}
