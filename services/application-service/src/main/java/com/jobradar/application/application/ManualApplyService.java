package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.CvVersionRegistry;
import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.PostingCatalog;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ApplyRoute;
import com.jobradar.application.domain.PostingFacts;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "I applied on the site": the one-tap path from a posting to the tracker.
 *
 * <p>Most postings are applied to on the company's own form, so the user should not have to propose,
 * approve and then mark the application by hand. This records it in one step and is safe to repeat:
 *
 * <ul>
 *   <li>no application yet: one is created and moved straight to APPLIED_MANUALLY. No
 *       {@code application.proposed} event is published, because nothing waits in the review queue
 *       and a "new proposal" notification would be noise;
 *   <li>a PROPOSED or APPROVED one: it moves to APPLIED_MANUALLY through {@link StatusService}, which
 *       refuses while an approved email is leaving;
 *   <li>anything later (sent, applied, an outcome, withdrawn): it is returned as it is.
 * </ul>
 *
 * Either way the follow-up reminder is scheduled by {@link Transitions}, as for any application that
 * waits for a reply.
 */
@Service
public class ManualApplyService {

    /** History note on the transition, so the tracker can say where the application came from. */
    public static final String APPLIED_ON_SITE = "applied on the site";

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final CvVersionRegistry cvVersions;
    private final PostingCatalog postings;
    private final SendLedger ledger;
    private final Transitions transitions;
    private final StatusService statuses;
    private final Clock clock;

    public ManualApplyService(ApplicationRepository applications, HistoryRepository history,
            CvVersionRegistry cvVersions, PostingCatalog postings, SendLedger ledger, Transitions transitions,
            StatusService statuses, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.cvVersions = cvVersions;
        this.postings = postings;
        this.ledger = ledger;
        this.transitions = transitions;
        this.statuses = statuses;
        this.clock = clock;
    }

    /** The application after the call, and whether this call created it (201) or found it (200). */
    public record Recorded(ApplicationView application, boolean created) {}

    @Transactional
    public Recorded recordApplied(UUID userId, UUID postingId, String note) {
        String historyNote = note == null || note.isBlank() ? APPLIED_ON_SITE : note.strip();
        Optional<Application> existing = applications.findByUserIdAndPostingId(userId, postingId);
        if (existing.isPresent()) {
            Application application = existing.get();
            ApplicationStatus status = application.status();
            if (status == ApplicationStatus.PROPOSED || status == ApplicationStatus.APPROVED) {
                return new Recorded(statuses.change(userId, application.id(), ApplicationStatus.APPLIED_MANUALLY,
                        historyNote), false);
            }
            // Already past applying: repeating the tap must not reset the follow-up clock or the history.
            return new Recorded(view(application), false);
        }
        PostingFacts posting = fetchPosting(postingId).orElseThrow(() -> Problems.postingNotFound(postingId));
        // The route is kept so the tracker shows the same "Apply on ..." target as the posting page.
        ApplyRoute route = ApplyRoute.of(posting, null).orElseThrow();
        UUID cvVersionId = cvVersions.latestFor(userId, postingId).orElse(null);
        Application application = Application.propose(userId, posting, cvVersionId, route.channel(), route.target(),
                null, ProposedBy.USER, clock.instant());
        applications.save(application);
        history.save(application.creationEntry(Actor.USER, null));
        transitions.move(application, ApplicationStatus.APPLIED_MANUALLY, Actor.USER, historyNote);
        return new Recorded(view(application), true);
    }

    private ApplicationView view(Application application) {
        String state = application.isEmail() ? ledger.state(application.id()).map(Enum::name).orElse(null) : null;
        return ApplicationView.of(application, state);
    }

    private Optional<PostingFacts> fetchPosting(UUID postingId) {
        try {
            return postings.find(postingId);
        } catch (DownstreamException e) {
            throw Problems.downstream(e.service());
        }
    }
}
