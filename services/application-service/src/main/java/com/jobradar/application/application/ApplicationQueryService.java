package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.view.ApplicationDetailView;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.DueFollowUpView;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.application.view.HistoryView;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ApplicationStateMachine;
import com.jobradar.application.domain.FollowUp;
import com.jobradar.application.domain.FollowUpStatus;
import com.jobradar.application.domain.GhostPolicy;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads for the review queue, the tracker and the follow-up list. Every read is scoped to the caller. */
@Service
@Transactional(readOnly = true)
public class ApplicationQueryService {

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final FollowUpRepository followUps;
    private final SendLedger ledger;
    private final GhostPolicy ghostPolicy;
    private final Clock clock;

    public ApplicationQueryService(ApplicationRepository applications, HistoryRepository history,
            FollowUpRepository followUps, SendLedger ledger, GhostPolicy ghostPolicy, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.followUps = followUps;
        this.ledger = ledger;
        this.ghostPolicy = ghostPolicy;
        this.clock = clock;
    }

    /** Newest first. {@code ?status=PROPOSED} is the review queue. The cursor is the last id of the page. */
    public CursorPage<ApplicationView> list(UUID userId, ApplicationStatus status, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        UUID before = cursor == null || cursor.isBlank() ? null : parseCursor(cursor);
        List<Application> rows = applications.page(userId, status, before, size + 1);
        boolean more = rows.size() > size;
        List<Application> page = more ? rows.subList(0, size) : rows;
        String next = more ? CursorPage.encode(page.getLast().id().toString()) : null;
        return CursorPage.of(page.stream().map(this::view).toList(), next);
    }

    /**
     * The caller's application for one posting, as a page of zero or one, so the posting page can show
     * "Applied 3 days ago" without loading the whole tracker.
     */
    public CursorPage<ApplicationView> forPosting(UUID userId, UUID postingId) {
        return CursorPage.of(applications.findByUserIdAndPostingId(userId, postingId).map(this::view).stream().toList(),
                null);
    }

    public ApplicationDetailView get(UUID userId, UUID id) {
        Application application = applications.findByIdAndUserId(id, userId)
                .orElseThrow(() -> Problems.applicationNotFound(id));
        List<HistoryView> entries = history.findByApplicationIdOrderByOccurredAtAsc(id).stream()
                .map(HistoryView::of).toList();
        List<FollowUpView> reminders = followUps.findByApplicationIdAndStatusIn(id, EnumSet.allOf(FollowUpStatus.class))
                .stream().map(FollowUpView::of).toList();
        return new ApplicationDetailView(view(application), entries, reminders,
                ghostPolicy.suggests(application, clock.instant()));
    }

    /** Follow-ups whose time has come, for applications still waiting for an answer. */
    public List<DueFollowUpView> dueFollowUps(UUID userId) {
        Instant now = clock.instant();
        return followUps.findByUserIdAndStatusOrderByDueAtAsc(userId, FollowUpStatus.DUE).stream()
                .map(f -> applications.findByIdAndUserId(f.applicationId(), userId).map(a -> due(f, a, now)))
                .flatMap(Optional::stream)
                .filter(d -> ApplicationStateMachine.awaitingReply(d.status()))
                .toList();
    }

    private DueFollowUpView due(FollowUp followUp, Application a, Instant now) {
        boolean ghost = ghostPolicy.suggests(a, now);
        long days = a.sentAt() == null ? 0 : Duration.between(a.sentAt(), now).toDays();
        return new DueFollowUpView(followUp.id(), a.id(), a.postingId(), a.postingTitle(), a.companyName(),
                a.status(), a.sentAt(), followUp.dueAt(), days, ghost, ghost ? ApplicationStatus.GHOSTED : null);
    }

    private ApplicationView view(Application application) {
        String state = application.isEmail() ? ledger.state(application.id()).map(Enum::name).orElse(null) : null;
        return ApplicationView.of(application, state);
    }

    private static UUID parseCursor(String cursor) {
        try {
            return UUID.fromString(CursorPage.decode(cursor));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-cursor", "Invalid cursor",
                    "the cursor is not one this API issued");
        }
    }
}
