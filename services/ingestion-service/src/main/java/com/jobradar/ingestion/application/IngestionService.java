package com.jobradar.ingestion.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.ingestion.application.port.CompanyStore;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.AtsBoard;
import com.jobradar.ingestion.domain.DeduplicationPolicy;
import com.jobradar.ingestion.domain.MaterialChanges;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.PostingAge;
import com.jobradar.ingestion.domain.PostingPreparer;
import com.jobradar.ingestion.domain.PreparedPosting;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.domain.TrustScorer;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The ingestion pipeline: prepare (normalise, detect the apply channel, score trust) → dedupe →
 * store → publish.
 *
 * <p>Each posting is stored in its own transaction together with its event: Spring Modulith writes
 * the event to the outbox table in that transaction and externalizes it to Kafka after commit, so a
 * posting is never stored without its event or announced without being stored. One bad posting
 * cannot roll back the rest of a run.
 */
@Service
public class IngestionService {

    /** Close reason used by {@link PostingCloser}; a re-listed posting past its deadline stays closed. */
    static final String DEADLINE_PASSED = "deadline-passed";

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final PostingStore postings;
    private final CompanyStore companies;
    private final PostingPreparer preparer;
    private final DeduplicationPolicy dedupe;
    private final TrustScorer trustScorer;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public IngestionService(PostingStore postings, CompanyStore companies, PostingPreparer preparer,
            DeduplicationPolicy dedupe, TrustScorer trustScorer, ApplicationEventPublisher events,
            TransactionTemplate transaction, Clock clock) {
        this.postings = postings;
        this.companies = companies;
        this.preparer = preparer;
        this.dedupe = dedupe;
        this.trustScorer = trustScorer;
        this.events = events;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Ingests the postings of one source run, each in its own transaction. */
    public BatchResult ingest(SourceDefinition source, List<RawPosting> raws) {
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        int duplicates = 0;
        int errors = 0;
        String firstError = null;
        for (RawPosting raw : raws) {
            try {
                IngestOutcome outcome = transaction.execute(status -> ingestOne(source, raw, null, false));
                switch (Objects.requireNonNull(outcome).kind()) {
                    case CREATED -> created++;
                    case UPDATED -> updated++;
                    case UNCHANGED -> unchanged++;
                    case DUPLICATE -> duplicates++;
                }
            } catch (RuntimeException e) {
                errors++;
                if (firstError == null) {
                    firstError = raw.externalId() + ": " + e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                log.warn("Failed to ingest {}:{}", raw.source(), raw.externalId(), e);
            }
        }
        return new BatchResult(raws.size(), created, updated, unchanged, duplicates, errors, firstError);
    }

    /**
     * Ingests one posting. Must run inside a transaction.
     *
     * @param source      the configured source that fetched it, or null for a manual posting
     * @param submittedBy the user who added it by hand, or null
     * @param forceHot    true for manual postings: the user is looking at them, so matching scores them first
     */
    public IngestOutcome ingestOne(SourceDefinition source, RawPosting raw, UUID submittedBy, boolean forceHot) {
        Instant now = clock.instant();
        PreparedPosting prepared = preparer.prepare(raw);
        String sourceKey = source == null ? null : source.key();

        Optional<Posting> existing = postings.findBySourceAndExternalId(prepared.source(), prepared.externalId());
        if (existing.isPresent()) {
            return refresh(existing.get(), prepared, source, now);
        }

        Optional<Posting> duplicateOf = dedupe.findDuplicate(prepared,
                postings.findDuplicateCandidates(prepared.apply().applyUrl(), prepared.apply().sourceUrl(),
                        prepared.contentHash(), now.minus(dedupe.contentWindow())),
                now);
        if (duplicateOf.isPresent()) {
            return mergeDuplicate(duplicateOf.get(), prepared, now);
        }

        Posting posting = Posting.create(UuidV7.next(clock), prepared, sourceKey, companyId(prepared, source), now, submittedBy);
        postings.insert(posting);
        Freshness freshness = forceHot ? Freshness.HOT : PostingAge.freshness(posting.postedAt(), now, now);
        events.publishEvent(new PostingIngested(posting.id(), posting.source(), posting.companyName(), posting.title(),
                posting.location(), posting.remotePolicy(), posting.postedAt(), posting.firstSeenAt(), freshness));
        return new IngestOutcome(IngestOutcome.Kind.CREATED, posting.id());
    }

    private IngestOutcome refresh(Posting existing, PreparedPosting prepared, SourceDefinition source, Instant now) {
        Posting refreshed = existing.refreshedWith(prepared, source == null ? null : source.key(),
                companyId(prepared, source), now);
        boolean stillPastDeadline = refreshed.deadline() != null && !refreshed.deadline().isAfter(now);
        if (!existing.open() && (DEADLINE_PASSED.equals(existing.closeReason()) || stillPastDeadline)) {
            // Listed again but its deadline has passed: the board is just slow to take it down.
            refreshed = refreshed.withClosure(existing.closedAt(), existing.closeReason());
        }
        List<String> changed = MaterialChanges.between(existing, refreshed);
        postings.update(refreshed);
        if (changed.isEmpty()) {
            return new IngestOutcome(IngestOutcome.Kind.UNCHANGED, existing.id());
        }
        events.publishEvent(new PostingUpdated(existing.id(), changed));
        return new IngestOutcome(IngestOutcome.Kind.UPDATED, existing.id());
    }

    private IngestOutcome mergeDuplicate(Posting canonical, PreparedPosting duplicate, Instant now) {
        Posting merged = dedupe.merge(canonical, duplicate, now);
        if (!Objects.equals(merged.description(), canonical.description())) {
            merged = merged.withTrust(trustScorer.assess(new TrustScorer.Input(merged.companyName(), merged.title(),
                    merged.description(), merged.applyUrl(), merged.applyEmail(), merged.level())));
        }
        List<String> changed = MaterialChanges.between(canonical, merged);
        postings.update(merged);
        if (!changed.isEmpty()) {
            events.publishEvent(new PostingUpdated(canonical.id(), changed));
        }
        return new IngestOutcome(IngestOutcome.Kind.DUPLICATE, canonical.id());
    }

    private UUID companyId(PreparedPosting prepared, SourceDefinition source) {
        if (prepared.companyName() == null || prepared.companyKey() == null || prepared.companyKey().isEmpty()) {
            return null;
        }
        return companies.upsert(prepared.companyName(), prepared.companyKey(), boardOf(source));
    }

    /** The ATS board a board source polls, so the company row learns its ATS. */
    static AtsBoard boardOf(SourceDefinition source) {
        if (source == null) {
            return null;
        }
        String token = source.config().string("boardToken");
        if (token == null) {
            return null;
        }
        return switch (source.type()) {
            case "greenhouse", "lever", "ashby", "smartrecruiters", "recruitee", "breezy", "personio" -> new AtsBoard(source.type(), token);
            case "workable-board" -> new AtsBoard("workable", token);
            default -> null;
        };
    }
}
