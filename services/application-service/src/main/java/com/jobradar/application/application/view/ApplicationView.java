package com.jobradar.application.application.view;

import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import java.time.Instant;
import java.util.UUID;

/**
 * An application as the web app reads it ({@code frontend/src/api/applications.ts}).
 *
 * @param coverNote the exact body that will be sent for EMAIL applications (prefilled from a template,
 *                  editable while PROPOSED): what the user approves is what leaves
 * @param target    the email address (EMAIL) or apply URL (every other channel)
 * @param applyUrl  set for channels JobRadar never submits: the link the UI opens so the user applies
 *                  themselves ("apply assist")
 * @param sendState the send ledger's state for EMAIL applications once a send was attempted
 * @param fitScore  not owned here (matching-service has it); always null, kept for the UI's schema
 * @param notes       the user's own notes, never sent anywhere
 * @param interviewAt when the interview is, once the user wrote it down
 */
public record ApplicationView(UUID id, UUID postingId, UUID cvVersionId, ApplyChannel channel, String target,
        String applyUrl, ApplicationStatus status, String coverNote, Instant createdAt,
        Instant updatedAt, Instant approvedAt, Instant sentAt, String postingTitle, String companyName,
        String source, Double fitScore, ProposedBy proposedBy, String sendState, String lastSendError, String notes,
        Instant interviewAt) {

    public static ApplicationView of(Application a, String sendState) {
        String applyUrl = a.channel() == ApplyChannel.EMAIL ? null : a.target();
        return new ApplicationView(a.id(), a.postingId(), a.cvVersionId(), a.channel(), a.target(), applyUrl,
                a.status(), a.coverNote(), a.createdAt(), a.updatedAt(), a.approvedAt(), a.sentAt(),
                a.postingTitle(), a.companyName(), a.postingSource(), null, a.proposedBy(), sendState,
                a.lastSendError(), a.notes(), a.interviewAt());
    }
}
