package com.jobradar.application.application.view;

import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;

public record HistoryView(ApplicationStatus from, ApplicationStatus to, Actor actor, String note, Instant occurredAt) {

    public static HistoryView of(HistoryEntry e) {
        return new HistoryView(e.fromStatus(), e.toStatus(), e.actor(), e.note(), e.occurredAt());
    }
}
