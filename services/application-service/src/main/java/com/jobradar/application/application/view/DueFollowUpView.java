package com.jobradar.application.application.view;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * A follow-up the user should act on now.
 *
 * @param ghostSuggested true once the ghost period has passed without a reply: the UI offers "Mark
 *                       ghosted", JobRadar never marks it by itself
 */
public record DueFollowUpView(UUID id, UUID applicationId, UUID postingId, String postingTitle, String companyName,
        ApplicationStatus status, Instant sentAt, Instant dueAt, long daysSinceSent, boolean ghostSuggested,
        ApplicationStatus suggestedStatus) {}
