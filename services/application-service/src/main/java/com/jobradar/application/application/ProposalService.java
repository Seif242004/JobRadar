package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.CvVersionRegistry;
import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.PostingCatalog;
import com.jobradar.application.application.port.ProfileDirectory;
import com.jobradar.application.application.port.ProfileDirectory.ProfileFacts;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.domain.Actor;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.ApplyRoute;
import com.jobradar.application.domain.EmailComposer;
import com.jobradar.application.domain.PostingFacts;
import com.jobradar.application.domain.ProposedBy;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates proposals: the review queue's items. A proposal sends nothing; it waits for the user's
 * approval. Two producers: {@code cv.tailored} (the pipeline) and {@code POST /applications} (the user,
 * or the agent on the user's token).
 */
@Service
public class ProposalService {

    private static final Logger log = LoggerFactory.getLogger(ProposalService.class);

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final CvVersionRegistry cvVersions;
    private final PostingCatalog postings;
    private final ProfileDirectory profiles;
    private final ApplicationEvents events;
    private final IdempotentConsumer idempotency;
    private final Clock clock;

    public ProposalService(ApplicationRepository applications, HistoryRepository history, CvVersionRegistry cvVersions,
            PostingCatalog postings, ProfileDirectory profiles, ApplicationEvents events,
            IdempotentConsumer idempotency, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.cvVersions = cvVersions;
        this.postings = postings;
        this.profiles = profiles;
        this.events = events;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    /** A proposal from the user or the agent. One application per posting: a second one is a 409. */
    @Transactional
    public ApplicationView propose(UUID userId, ProposalCommand command, ProposedBy proposedBy) {
        applications.findByUserIdAndPostingId(userId, command.postingId()).ifPresent(existing -> {
            throw existing.status() == ApplicationStatus.PROPOSED
                    ? Problems.alreadyProposed(existing.id())
                    : Problems.applicationExists(existing.id());
        });
        UUID cvVersionId = command.cvVersionId();
        if (cvVersionId != null && !cvVersions.belongsTo(cvVersionId, userId)) {
            throw Problems.unknownCvVersion(cvVersionId);
        }
        if (cvVersionId == null) {
            cvVersionId = cvVersions.latestFor(userId, command.postingId()).orElse(null);
        }
        PostingFacts posting = fetchPosting(command.postingId())
                .orElseThrow(() -> Problems.postingNotFound(command.postingId()));
        ApplyRoute route = ApplyRoute.of(posting, command.channel()).orElseThrow(Problems::noEmailTarget);
        Application application = create(userId, posting, route, cvVersionId, command.coverNote(), proposedBy);
        return ApplicationView.of(application, null);
    }

    /**
     * The pipeline tailored a CV for a posting: propose it, or attach the newer CV to a proposal that is
     * still waiting. Redeliveries are skipped through {@code processed_event}.
     */
    @Transactional
    public void onCvTailored(UUID eventId, CvTailored event) {
        if (!idempotency.firstDelivery(eventId)) {
            log.debug("Skipping duplicate cv.tailored {}", eventId);
            return;
        }
        cvVersions.record(event.cvVersionId(), event.userId(), event.postingId(), event.atsScore(), clock.instant());
        Optional<Application> existing = applications.findByUserIdAndPostingId(event.userId(), event.postingId());
        if (existing.isPresent()) {
            if (existing.get().attachCv(event.cvVersionId(), clock.instant())) {
                applications.save(existing.get());
                log.info("Attached CV version {} to proposal {}", event.cvVersionId(), existing.get().id());
            }
            return;
        }
        // A missing posting is an answer (deleted, or its transaction rolled back), not a retryable failure;
        // an unavailable ingestion-service throws and the record is retried, then dead-lettered.
        Optional<PostingFacts> posting = postings.find(event.postingId());
        if (posting.isEmpty() || posting.get().isClosed()) {
            log.info("Not proposing posting {} for user {}: {}", event.postingId(), event.userId(),
                    posting.isEmpty() ? "not found" : "closed");
            return;
        }
        ApplyRoute route = ApplyRoute.of(posting.get(), null).orElseThrow();
        Application created = create(event.userId(), posting.get(), route, event.cvVersionId(), null, ProposedBy.SYSTEM);
        log.info("Proposed application {} for user {} posting {} ({})", created.id(), event.userId(),
                event.postingId(), created.channel());
    }

    private Application create(UUID userId, PostingFacts posting, ApplyRoute route, UUID cvVersionId,
            String coverNote, ProposedBy proposedBy) {
        String note = coverNote;
        if (route.channel() == ApplyChannel.EMAIL && (note == null || note.isBlank())) {
            // The body that will be sent is stored up front, so the review queue shows exactly what leaves.
            note = defaultNote(userId, posting);
        }
        Application application = Application.propose(userId, posting, cvVersionId, route.channel(), route.target(),
                note, proposedBy, clock.instant());
        applications.save(application);
        history.save(application.creationEntry(proposedBy == ProposedBy.SYSTEM ? Actor.SYSTEM : Actor.USER,
                proposedBy == ProposedBy.AGENT ? "proposed by the agent" : null));
        events.proposed(application);
        return application;
    }

    private String defaultNote(UUID userId, PostingFacts posting) {
        Optional<ProfileFacts> profile;
        try {
            profile = profiles.find(userId);
        } catch (DownstreamException e) {
            // The note is editable before approval; a missing signature is better than no proposal.
            log.warn("Profile unavailable for the default note of user {}: {}", userId, e.getMessage());
            profile = Optional.empty();
        }
        String title = posting.title() == null ? "the open position" : posting.title();
        return EmailComposer.defaultBody(title, posting.companyName(),
                profile.map(ProfileFacts::fullName).orElse(null), profile.map(ProfileFacts::email).orElse(null));
    }

    private Optional<PostingFacts> fetchPosting(UUID postingId) {
        try {
            return postings.find(postingId);
        } catch (DownstreamException e) {
            throw Problems.downstream(e.service());
        }
    }
}
