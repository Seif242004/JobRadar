package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.port.SendLedger.State;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.GhostPolicy;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.application.domain.IllegalTransitionException;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The user's own updates: "I applied on the site", "they replied", "interview", "skip". The state
 * machine says which edges exist; this class adds who may take them:
 *
 * <ul>
 *   <li>APPROVED only through the approve endpoint, which enforces the daily cap;
 *   <li>SENT only by the sender, except to confirm an email whose send was uncertain;
 *   <li>GHOSTED only after the ghost period without a reply;
 *   <li>nothing that could race with an email that is being sent.
 * </ul>
 */
@Service
public class StatusService {

    public static final String SKIPPED = "skipped";

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final SendLedger ledger;
    private final Transitions transitions;
    private final GhostPolicy ghostPolicy;
    private final Clock clock;

    public StatusService(ApplicationRepository applications, HistoryRepository history, SendLedger ledger, Transitions transitions,
            GhostPolicy ghostPolicy, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.ledger = ledger;
        this.transitions = transitions;
        this.ghostPolicy = ghostPolicy;
        this.clock = clock;
    }

    @Transactional
    public ApplicationView change(UUID userId, UUID applicationId, ApplicationStatus to, String note) {
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        Optional<State> send = ledger.state(applicationId);
        switch (to) {
            case PROPOSED, APPROVED -> throw Problems.useApproveEndpoint();
            case SENT -> {
                if (send.orElse(null) != State.UNCERTAIN) {
                    throw Problems.onlySystemSends();
                }
                ledger.confirmSent(applicationId, clock.instant());
                guard(() -> transitions.markSent(application, null));
                return view(application);
            }
            case GHOSTED -> {
                if (!ghostPolicy.mayMark(application, clock.instant())) {
                    throw Problems.tooEarlyToGhost(ghostPolicy.suggestedFrom(application));
                }
            }
            case APPLIED_MANUALLY, WITHDRAWN -> {
                // The email is leaving right now, or the ledger knows it left: the user must not record
                // otherwise. After an UNCERTAIN send the user has checked their Sent folder and decides.
                boolean leaving = send.filter(s -> s == State.IN_FLIGHT || s == State.SENT).isPresent();
                if (leaving && application.status() == ApplicationStatus.APPROVED) {
                    throw Problems.sendInProgress();
                }
            }
            default -> { }
        }
        guard(() -> transitions.move(application, to, Actor.USER, note));
        return view(application);
    }

    /** "Not for me": a proposal the user passes on is WITHDRAWN with note {@code skipped} (docs/v2/03). */
    @Transactional
    public ApplicationView skip(UUID userId, UUID applicationId) {
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        if (application.status() != ApplicationStatus.PROPOSED) {
            throw Problems.illegalTransition(new IllegalTransitionException(application.status(), ApplicationStatus.WITHDRAWN));
        }
        transitions.move(application, ApplicationStatus.WITHDRAWN, Actor.USER, SKIPPED);
        return view(application);
    }

    /** Takes back the user's last change, as if it never happened. */
    @Transactional
    public ApplicationView undo(UUID userId, UUID applicationId) {
        Application application = find(userId, applicationId);
        List<HistoryEntry> entries = new ArrayList<>(history.findByApplicationIdOrderByOccurredAtAsc(applicationId));
        // By stage and not only by time: creating and applying in one tap can carry the same instant.
        HistoryEntry last = entries.reversed().stream().filter(application::mayUndo).findFirst()
                .orElseThrow(Problems::nothingToUndo);
        entries.remove(last);
        if (entries.isEmpty() || entries.getLast().occurredAt().isAfter(last.occurredAt())) {
            throw Problems.nothingToUndo();
        }
        transitions.undo(application, last, entries.getLast());
        return view(application);
    }

    /** The user's own notes, at any stage. */
    @Transactional
    public ApplicationView writeNotes(UUID userId, UUID applicationId, String notes) {
        Application application = find(userId, applicationId);
        application.writeNotes(notes);
        applications.save(application);
        return view(application);
    }

    /** When the interview is; null when it is off. */
    @Transactional
    public ApplicationView planInterview(UUID userId, UUID applicationId, Instant at) {
        Application application = find(userId, applicationId);
        application.planInterview(at);
        applications.save(application);
        return view(application);
    }

    private Application find(UUID userId, UUID applicationId) {
        return applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
    }

    @Transactional
    public ApplicationView editCoverNote(UUID userId, UUID applicationId, String coverNote) {
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        if (application.status() != ApplicationStatus.PROPOSED) {
            throw Problems.notEditable();
        }
        application.editCoverNote(coverNote, clock.instant());
        applications.save(application);
        return view(application);
    }

    private ApplicationView view(Application application) {
        return ApplicationView.of(application, ledger.state(application.id()).map(Enum::name).orElse(null));
    }

    private static void guard(Runnable transition) {
        try {
            transition.run();
        } catch (IllegalTransitionException e) {
            throw Problems.illegalTransition(e);
        }
    }
}
