package com.jobradar.tailoring.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.TailorTrigger;
import com.jobradar.tailoring.domain.profile.Profile;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The lifecycle of one CV version around the {@link TailoringPipeline}: a PENDING row first (so the
 * user and a redelivered event can see the run is under way), then the slow work outside any
 * transaction (LLM, rendering, storage), then READY together with {@code cv.tailored} in one
 * transaction (the outbox), or FAILED.
 */
public class TailoringRunner {

    private static final Logger log = LoggerFactory.getLogger(TailoringRunner.class);

    private final TailoringPipeline pipeline;
    private final CvVersionStore versions;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TailoringRunner(TailoringPipeline pipeline, CvVersionStore versions, ApplicationEventPublisher events,
            TransactionTemplate tx, Clock clock) {
        this.pipeline = pipeline;
        this.versions = versions;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    /** A new PENDING version; call inside the caller's transaction when it must commit with other rows. */
    public CvVersion createPending(UUID userId, Posting posting, UUID baseCvId, TailorTrigger trigger) {
        CvVersion pending = CvVersion.pending(UuidV7.next(clock), userId, posting, baseCvId, trigger, clock.instant());
        versions.insert(pending);
        return pending;
    }

    /**
     * Runs the pipeline for a PENDING version.
     *
     * @return the READY version
     * @throws RuntimeException the pipeline's failure, after the version was marked FAILED
     */
    public CvVersion run(CvVersion pending, Profile profile, Posting posting) {
        TailoredCv result;
        try {
            result = pipeline.tailor(pending.id(), profile, posting, Optional.ofNullable(pending.baseCvId()));
        } catch (RuntimeException e) {
            log.warn("Tailoring failed cvVersion={} user={} posting={}: {}", pending.id(), pending.userId(),
                    pending.postingId(), e.toString());
            tx.executeWithoutResult(status -> versions.markFailed(pending.id(), errorMessage(e), clock.instant()));
            throw e;
        }
        return Objects.requireNonNull(tx.execute(status -> {
            CvVersion ready = versions.markReady(pending.id(), result, clock.instant());
            // Same transaction as the row: Modulith's outbox publishes it after commit, or retries it.
            events.publishEvent(new CvTailored(ready.userId(), ready.postingId(), ready.id(),
                    ready.atsScore() == null ? 0.0 : ready.atsScore(), ready.pdfKey()));
            return ready;
        }));
    }

    /** What the user sees on a FAILED version: the reason, never a stack trace or a downstream URL. */
    static String errorMessage(RuntimeException e) {
        if (e instanceof CvDoesNotFitException) {
            return e.getMessage();
        }
        if (e instanceof DownstreamException d) {
            return d.service() + " was " + d.reason() + "; try again later";
        }
        if (e instanceof CvStorage.StorageException) {
            return "the PDF could not be stored; try again later";
        }
        return "tailoring failed unexpectedly; try again later";
    }
}
