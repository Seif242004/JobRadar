package com.jobradar.notification.application;

import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.InterviewSoon;
import com.jobradar.notification.application.port.ApplicationViewStore;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.NotificationTexts;
import com.jobradar.notification.domain.PostingInfo;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the local view of the user's applications current and tells the user, in the app only,
 * about the lifecycle steps they did not take themselves: a proposal in the review queue, a sent
 * application, an employer's answer.
 */
@Service
public class ApplicationActivityService {

    private final ApplicationViewStore applications;
    private final PostingLookup postings;
    private final Notifier notifier;
    private final PreferencesService preferences;
    private final IdempotentConsumer idempotency;
    private final Clock clock;

    public ApplicationActivityService(ApplicationViewStore applications, PostingLookup postings, Notifier notifier,
            PreferencesService preferences, IdempotentConsumer idempotency, Clock clock) {
        this.applications = applications;
        this.postings = postings;
        this.notifier = notifier;
        this.preferences = preferences;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @Transactional
    public void onProposed(UUID eventId, ApplicationProposed event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        applications.upsertStatus(event.applicationId(), event.userId(), event.postingId(), ApplicationStatus.PROPOSED,
                clock.instant());
        notifier.notify(event.userId(), NotificationTexts.proposed(event.applicationId(), event.postingId(),
                posting(event.postingId())));
    }

    @Transactional
    public void onApproved(UUID eventId, ApplicationApproved event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        // The user approved it themselves in the web app: nothing to tell, but it leaves the queue.
        applications.upsertStatus(event.applicationId(), event.userId(), event.postingId(), ApplicationStatus.APPROVED,
                clock.instant());
    }

    @Transactional
    public void onSent(UUID eventId, ApplicationSent event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        Instant now = clock.instant();
        applications.markSent(event.applicationId(), event.userId(), event.postingId(),
                event.sentAt() == null ? now : event.sentAt(), now);
        notifier.notify(event.userId(), NotificationTexts.sent(event.applicationId(), event.postingId(),
                posting(event.postingId())));
    }

    @Transactional
    public void onStatusChanged(UUID eventId, Instant occurredAt, ApplicationStatusChanged event) {
        if (!idempotency.firstDelivery(eventId)) {
            return;
        }
        Instant now = clock.instant();
        if (event.to() == ApplicationStatus.SENT || event.to() == ApplicationStatus.APPLIED_MANUALLY) {
            // Keeps the follow-up clock right even if application.sent is never published for a manual apply.
            applications.markSent(event.applicationId(), event.userId(), event.postingId(),
                    occurredAt == null ? now : occurredAt, now);
        }
        applications.upsertStatus(event.applicationId(), event.userId(), event.postingId(), event.to(), now);
        NotificationTexts.statusChanged(event.applicationId(), event.postingId(), posting(event.postingId()), event.to())
                .ifPresent(draft -> notifier.notify(event.userId(), draft));
    }

    @Transactional
    public void onInterviewSoon(UUID eventId, InterviewSoon event) {
        // Late by a sleeping server, it would announce what is already over.
        if (!idempotency.firstDelivery(eventId) || event.interviewAt().isBefore(clock.instant())) {
            return;
        }
        LocalDateTime at = LocalDateTime.ofInstant(event.interviewAt(),
                preferences.getOrCreate(event.userId(), null).zone());
        notifier.notify(event.userId(), NotificationTexts.interviewSoon(event.applicationId(), event.postingId(),
                posting(event.postingId()), at));
    }

    private PostingInfo posting(UUID postingId) {
        return postingId == null ? null : postings.find(postingId).orElse(null);
    }
}
