package com.jobradar.ingestion.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.ingestion.application.port.CompanyStore;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.application.port.PostingStore.Listed;
import com.jobradar.ingestion.domain.AtsBoard;
import com.jobradar.ingestion.domain.DeduplicationPolicy;
import com.jobradar.ingestion.domain.ListingFingerprint;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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

    /** Reasons that an unchanged listing does not undo. */
    private static final Set<String> CLOSED_FOR_GOOD = Set.of(DEADLINE_PASSED, PostingCloser.LINK_CLOSED);

    /** Listings compared with the catalog per query. */
    private static final int LOOKUP_BATCH = 500;

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final PostingStore postings;
    private final CompanyStore companies;
    private final PostingPreparer preparer;
    private final DeduplicationPolicy dedupe;
    private final TrustScorer trustScorer;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Clock clock;
    /**
     * Held while a source run stores something. Dozens of runs share a pool of two connections in the free
     * deployment, and each asks for one again the moment it gives one back: on 2026-12-25 other callers
     * waited over 30 seconds for their turn and failed, matching's reads of new postings among them. First
     * come, first served, so no run waits forever either.
     */
    private final Semaphore storing;

    public IngestionService(PostingStore postings, CompanyStore companies, PostingPreparer preparer,
            DeduplicationPolicy dedupe, TrustScorer trustScorer, ApplicationEventPublisher events,
            TransactionTemplate transaction, Clock clock) {
        this(postings, companies, preparer, dedupe, trustScorer, events, transaction, clock, 0);
    }

    /** @param concurrentStores source runs that may use the database at once; 0 for no limit */
    @Autowired
    public IngestionService(PostingStore postings, CompanyStore companies, PostingPreparer preparer,
            DeduplicationPolicy dedupe, TrustScorer trustScorer, ApplicationEventPublisher events,
            TransactionTemplate transaction, Clock clock,
            @Value("${jobradar.ingestion.concurrent-stores:0}") int concurrentStores) {
        this.postings = postings;
        this.companies = companies;
        this.preparer = preparer;
        this.dedupe = dedupe;
        this.trustScorer = trustScorer;
        this.events = events;
        this.transaction = transaction;
        this.clock = clock;
        this.storing = new Semaphore(concurrentStores > 0 ? concurrentStores : Integer.MAX_VALUE, true);
    }

    /** {@link #ingest(SourceDefinition, List, boolean)} for a source that lists every job of one board. */
    public BatchResult ingest(SourceDefinition source, List<RawPosting> raws) {
        return ingest(source, raws, true);
    }

    /**
     * Ingests the postings of one source run, each in its own transaction.
     *
     * @param completeListing the source lists all of a board, so its key on a posting decides what is closed as
     *                        gone. Searches overlap instead: two of them can list one job.
     */
    public BatchResult ingest(SourceDefinition source, List<RawPosting> raws, boolean completeListing) {
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        int duplicates = 0;
        int errors = 0;
        String firstError = null;
        List<RawPosting> toStore = new ArrayList<>();
        for (int from = 0; from < raws.size(); from += LOOKUP_BATCH) {
            List<RawPosting> batch = raws.subList(from, Math.min(raws.size(), from + LOOKUP_BATCH));
            List<RawPosting> changed = inTurn(() -> markUnchanged(source, batch, completeListing));
            unchanged += batch.size() - changed.size();
            toStore.addAll(changed);
        }
        for (RawPosting raw : toStore) {
            try {
                IngestOutcome outcome =
                        inTurn(() -> transaction.execute(status -> ingestOne(source, raw, null, false)));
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

    /** Runs {@code work} once it is this source run's turn to use the database. */
    private <T> T inTurn(Supplier<T> work) {
        storing.acquireUninterruptibly();
        try {
            return work.get();
        } finally {
            storing.release();
        }
    }

    /**
     * Marks the listings that are exactly as stored as seen, in one statement, and returns the others
     * (new, changed, closed or never fingerprinted) for {@link #ingestOne}. Most of a board is the same
     * as an hour ago; reading and rewriting each of those postings used to be most of what a refresh
     * asked of the database.
     *
     * <p>A job closed for good (its deadline passed, or its own page says it is closed) that a slow site still
     * lists the same way is left closed, unread. It used to be read and rewritten every hour, and one whose
     * page said closed was even opened again until the next check of that page.
     */
    private List<RawPosting> markUnchanged(SourceDefinition source, List<RawPosting> batch, boolean completeListing) {
        Map<String, Map<String, Listed>> known = new HashMap<>();
        batch.stream().collect(Collectors.groupingBy(RawPosting::source,
                        Collectors.mapping(RawPosting::externalId, Collectors.toSet())))
                .forEach((type, ids) -> known.put(type, postings.findListed(type, ids)));
        List<RawPosting> rest = new ArrayList<>();
        List<UUID> seen = new ArrayList<>();
        for (RawPosting raw : batch) {
            Listed listed = known.get(raw.source()).get(raw.externalId());
            if (listed == null || listed.fingerprint() == null || !listed.fingerprint().equals(fingerprint(raw))) {
                rest.add(raw);
            } else if (listed.open()) {
                if (listed.alias() || !completeListing || Objects.equals(listed.sourceKey(), source.key())) {
                    seen.add(listed.postingId());
                } else {
                    rest.add(raw);
                }
            } else if (listed.closeReason() == null || !CLOSED_FOR_GOOD.contains(listed.closeReason())) {
                rest.add(raw);
            }
        }
        if (!seen.isEmpty()) {
            transaction.executeWithoutResult(status -> postings.markSeen(seen, clock.instant()));
        }
        return rest;
    }

    /** Null for a posting that cannot be prepared; {@link #ingestOne} then reports why. */
    private String fingerprint(RawPosting raw) {
        try {
            return ListingFingerprint.of(preparer.prepare(raw));
        } catch (RuntimeException e) {
            return null;
        }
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
            if (source != null) {
                postings.recordAlias(prepared.source(), prepared.externalId(), duplicateOf.get().id(),
                        ListingFingerprint.of(prepared));
            }
            return mergeDuplicate(duplicateOf.get(), prepared, now);
        }

        Posting posting = Posting.create(UuidV7.next(clock), prepared, sourceKey, companyId(prepared, source), now, submittedBy);
        postings.insert(posting);
        postings.recordListing(posting.id(), ListingFingerprint.of(prepared));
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
        postings.recordListing(existing.id(), ListingFingerprint.of(prepared));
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
