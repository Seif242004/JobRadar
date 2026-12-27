package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.PostingSearch;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Read side of the catalog: search with cursor paging, single lookups and the internal batch lookup. */
@Service
public class PostingQueryService {

    /** Largest {@code POST /internal/postings/batch}; matching asks for one candidate page at a time. */
    public static final int MAX_BATCH = 200;

    /** How long a job page may be answered from memory. Jobs change when the hourly update runs, elsewhere. */
    public static final Duration PAGE_KEEP = Duration.ofMinutes(5);
    /** A page is a few kB, so this many stay under about 2 MB of the free host's heap. */
    static final int PAGES_KEPT = 200;

    private record Page(Posting posting, Instant readAt) {}

    private final PostingStore postings;
    private final Clock clock;
    private final Map<UUID, Page> pages = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Page> eldest) {
            return size() > PAGES_KEPT;
        }
    };

    public PostingQueryService(PostingStore postings, Clock clock) {
        this.postings = postings;
        this.clock = clock;
    }

    /**
     * A job as its page shows it. The best jobs are opened by many people and are the same for all of them, so
     * the last ones read are kept in memory. Services that work on a posting use {@link #get}, always current.
     */
    public Posting page(UUID id) {
        Instant now = clock.instant();
        synchronized (pages) {
            Page kept = pages.get(id);
            if (kept != null && now.isBefore(kept.readAt().plus(PAGE_KEEP))) {
                return kept.posting();
            }
        }
        Posting posting = get(id);
        synchronized (pages) {
            pages.put(id, new Page(posting, now));
        }
        return posting;
    }

    public Posting get(UUID id) {
        return postings.findById(id).orElseThrow(() -> ApiException.notFound("Posting", id));
    }

    /** The postings that exist among {@code ids}, in the order asked for; unknown IDs are left out. */
    public List<Posting> batch(Collection<UUID> ids) {
        LinkedHashSet<UUID> unique = new LinkedHashSet<>(ids);
        if (unique.size() > MAX_BATCH) {
            throw ApiException.badRequest("batch-too-large", "Batch too large", "ask for at most " + MAX_BATCH + " ids");
        }
        if (unique.isEmpty()) {
            return List.of();
        }
        Map<UUID, Posting> found = postings.findByIds(unique).stream()
                .collect(Collectors.toMap(Posting::id, Function.identity()));
        List<Posting> ordered = new ArrayList<>(found.size());
        for (UUID id : unique) {
            Posting posting = found.get(id);
            if (posting != null) {
                ordered.add(posting);
            }
        }
        return ordered;
    }

    public CursorPage<Posting> search(PostingFilter filter, String cursor, Integer requestedLimit) {
        int limit = CursorPage.limit(requestedLimit);
        Instant afterSeenAt = null;
        UUID afterId = null;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = CursorPage.decode(cursor).split("\\|", 2);
            try {
                afterSeenAt = Instant.parse(parts[0]);
                afterId = UUID.fromString(parts[1]);
            } catch (DateTimeParseException | IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
            }
        }
        if (filter.minTrust() != null && (filter.minTrust() < 0 || filter.minTrust() > 1)) {
            throw ApiException.badRequest("invalid-filter", "Invalid filter", "minTrust must be between 0 and 1");
        }
        List<Posting> rows = postings.search(new PostingSearch(blankToNull(filter.q()), blankToNull(filter.source()),
                filter.remotePolicy(), filter.level(), filter.postedAfter(), filter.minTrust(), filter.includeClosed(),
                afterSeenAt, afterId, limit));
        if (rows.size() <= limit) {
            return CursorPage.of(rows, null);
        }
        List<Posting> page = rows.subList(0, limit);
        Posting last = page.get(page.size() - 1);
        return CursorPage.of(page, CursorPage.encode(last.firstSeenAt() + "|" + last.id()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
