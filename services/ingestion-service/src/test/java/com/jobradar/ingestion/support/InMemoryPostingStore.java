package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.PostingSearch;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.Posting;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** A posting store with the JDBC store's semantics, minus full-text search. */
public class InMemoryPostingStore implements PostingStore {

    private final Map<UUID, Posting> rows = new LinkedHashMap<>();

    public List<Posting> all() {
        return List.copyOf(rows.values());
    }

    public Posting get(UUID id) {
        return rows.get(id);
    }

    @Override
    public Optional<Posting> findById(UUID id) {
        return Optional.ofNullable(rows.get(id));
    }

    @Override
    public List<Posting> findByIds(Collection<UUID> ids) {
        return ids.stream().map(rows::get).filter(Objects::nonNull).toList();
    }

    @Override
    public Optional<Posting> findBySourceAndExternalId(String source, String externalId) {
        fullReads++;
        return rows.values().stream()
                .filter(p -> p.source().equals(source) && p.externalId().equals(externalId))
                .findFirst();
    }

    @Override
    public List<Posting> findDuplicateCandidates(String url, String sourceUrl, String contentHash, Instant hashSince) {
        return rows.values().stream()
                .filter(Posting::open)
                .filter(p -> matchesUrl(p, url) || matchesUrl(p, sourceUrl)
                        || (contentHash != null && contentHash.equals(p.contentHash()) && !p.firstSeenAt().isBefore(hashSince)))
                .toList();
    }

    private static boolean matchesUrl(Posting p, String url) {
        return url != null && (url.equals(p.applyUrl()) || url.equals(p.sourceUrl()));
    }

    private final Map<UUID, String> listings = new LinkedHashMap<>();
    private final Map<String, Map.Entry<UUID, String>> aliases = new LinkedHashMap<>();
    /** Whole postings read or written one by one: what an unchanged listing must not cost. */
    public int fullReads;
    public int fullWrites;

    @Override
    public Map<String, Listed> findListed(String source, Collection<String> externalIds) {
        Map<String, Listed> listed = new LinkedHashMap<>();
        for (String id : externalIds) {
            Map.Entry<UUID, String> alias = aliases.get(source + "/" + id);
            if (alias != null) {
                Posting p = rows.get(alias.getKey());
                listed.put(id, new Listed(p.id(), alias.getValue(), p.sourceKey(), p.open(), p.closeReason(), true));
            }
            rows.values().stream().filter(p -> p.source().equals(source) && p.externalId().equals(id)).findFirst()
                    .ifPresent(p -> listed.put(id, new Listed(p.id(), listings.get(p.id()), p.sourceKey(), p.open(), p.closeReason(), false)));
        }
        return listed;
    }

    @Override
    public void markSeen(Collection<UUID> ids, Instant seenAt) {
        for (UUID id : ids) {
            Posting p = rows.get(id);
            if (p.open()) {
                rows.put(id, withMissedRuns(p.withLastSeenAt(seenAt), 0));
            }
        }
    }

    @Override
    public void recordListing(UUID id, String fingerprint) {
        listings.put(id, fingerprint);
    }

    @Override
    public void recordAlias(String source, String externalId, UUID postingId, String fingerprint) {
        aliases.put(source + "/" + externalId, Map.entry(postingId, fingerprint));
    }

    private static Posting withMissedRuns(Posting p, int missedRuns) {
        return new Posting(p.id(), p.source(), p.sourceKey(), p.externalId(), p.companyId(), p.companyName(), p.title(),
                p.location(), p.remotePolicy(), p.level(), p.jobType(), p.description(), p.applyUrl(), p.applyChannel(),
                p.applyEmail(), p.sourceUrl(), p.contentHash(), p.postedAt(), p.firstSeenAt(), p.lastSeenAt(),
                p.closedAt(), p.closeReason(), missedRuns, p.deadline(), p.trust(), p.submittedBy());
    }

    @Override
    public void insert(Posting posting) {
        if (findBySourceAndExternalId(posting.source(), posting.externalId()).isPresent()) {
            throw new org.springframework.dao.DuplicateKeyException("posting " + posting.source() + "/" + posting.externalId());
        }
        rows.put(posting.id(), posting);
    }

    @Override
    public void update(Posting posting) {
        fullWrites++;
        rows.put(posting.id(), posting);
    }

    @Override
    public List<com.jobradar.ingestion.application.SourceStats.PerSource> countOpenBySource(Instant since) {
        return rows.values().stream().filter(Posting::open)
                .collect(java.util.stream.Collectors.groupingBy(p -> String.valueOf(p.sourceKey()),
                        java.util.TreeMap::new, java.util.stream.Collectors.toList()))
                .entrySet().stream()
                .map(e -> new com.jobradar.ingestion.application.SourceStats.PerSource(
                        "null".equals(e.getKey()) ? null : e.getKey(), e.getValue().size(),
                        e.getValue().stream().filter(p -> !p.firstSeenAt().isBefore(since)).count()))
                .toList();
    }

    @Override
    public List<UUID> recordMissedRun(String sourceKey, Instant runStartedAt, int threshold) {
        List<UUID> due = new ArrayList<>();
        for (Posting p : List.copyOf(rows.values())) {
            if (p.open() && sourceKey.equals(p.sourceKey()) && p.lastSeenAt().isBefore(runStartedAt)) {
                Posting missed = withMissedRuns(p, p.missedRuns() + 1);
                rows.put(p.id(), missed);
                if (missed.missedRuns() >= threshold) {
                    due.add(p.id());
                }
            }
        }
        return due;
    }

    @Override
    public boolean close(UUID id, Instant closedAt, String reason) {
        Posting p = rows.get(id);
        if (p == null || !p.open()) {
            return false;
        }
        rows.put(id, p.withClosure(closedAt, reason));
        return true;
    }

    @Override
    public List<UUID> findOpenPastDeadline(Instant now, int limit) {
        return rows.values().stream()
                .filter(p -> p.open() && p.deadline() != null && !p.deadline().isAfter(now))
                .map(Posting::id)
                .limit(limit)
                .toList();
    }

    @Override
    public List<UUID> findOpenNotSeenSince(Instant cutoff, int limit) {
        return rows.values().stream()
                .filter(p -> p.open() && p.submittedBy() == null && p.lastSeenAt().isBefore(cutoff))
                .sorted(java.util.Comparator.comparing(Posting::lastSeenAt))
                .map(Posting::id)
                .limit(limit)
                .toList();
    }

    private final Map<UUID, Instant> linkCheckedAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Integer> linkMisses = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public List<LinkToCheck> findLinksToCheck(java.util.Set<String> skipSources, Instant checkedBefore,
            Instant retryBefore, int limit) {
        return rows.values().stream()
                .filter(p -> p.open() && p.submittedBy() == null && p.applyUrl() != null
                        && (p.applyUrl().startsWith("https://") || p.applyUrl().startsWith("http://"))
                        && !skipSources.contains(p.source()))
                .filter(p -> {
                    Instant at = linkCheckedAt.get(p.id());
                    int misses = linkMisses.getOrDefault(p.id(), 0);
                    return at == null || at.isBefore(checkedBefore) || (misses > 0 && at.isBefore(retryBefore));
                })
                .sorted(Comparator.comparing((Posting p) -> linkCheckedAt.getOrDefault(p.id(), Instant.MIN)))
                .limit(limit)
                .map(p -> new LinkToCheck(p.id(), p.applyUrl(), linkMisses.getOrDefault(p.id(), 0)))
                .toList();
    }

    @Override
    public void recordLinkCheck(UUID id, Instant checkedAt, int misses) {
        linkCheckedAt.put(id, checkedAt);
        linkMisses.put(id, misses);
    }

    public int linkMisses(UUID id) {
        return linkMisses.getOrDefault(id, 0);
    }

    @Override
    public List<Posting> search(PostingSearch search) {
        return rows.values().stream()
                .filter(p -> search.includeClosed() || p.open())
                .filter(p -> search.source() == null || search.source().equals(p.source()))
                .filter(p -> search.minTrust() == null || p.trust().score() >= search.minTrust())
                .filter(p -> search.afterSeenAt() == null
                        || p.firstSeenAt().isBefore(search.afterSeenAt())
                        || (p.firstSeenAt().equals(search.afterSeenAt()) && p.id().compareTo(search.afterId()) < 0))
                .sorted(Comparator.comparing(Posting::firstSeenAt).thenComparing(Posting::id).reversed())
                .limit(search.limit() + 1L)
                .toList();
    }
}
