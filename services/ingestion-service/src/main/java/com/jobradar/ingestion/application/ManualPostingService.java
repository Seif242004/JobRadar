package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.IdempotencyStore;
import com.jobradar.ingestion.application.port.IdempotencyStore.StoredResponse;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.application.port.PostingPageReader;
import com.jobradar.ingestion.application.port.PostingStore;
import com.jobradar.ingestion.domain.ManualSource;
import com.jobradar.ingestion.domain.PastedText;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.PostingNormalizer;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code POST /postings/manual}: turns a pasted link or text into a catalog posting, through the
 * same pipeline as scheduled sources (so dedupe, trust and events behave identically).
 *
 * <p>An {@code Idempotency-Key} replayed within 24 hours returns the first answer without fetching
 * anything again; the same key with a different body is rejected.
 */
@Service
public class ManualPostingService {

    static final Duration REPLAY_WINDOW = Duration.ofHours(24);
    private static final int MAX_TEXT_CHARS = 50_000;

    private final PostingPageReader pageReader;
    private final PostingStore postings;
    private final IngestionService ingestion;
    private final IdempotencyStore idempotency;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ManualPostingService(PostingPageReader pageReader, PostingStore postings, IngestionService ingestion,
            IdempotencyStore idempotency, TransactionTemplate transaction, Clock clock) {
        this.pageReader = pageReader;
        this.postings = postings;
        this.ingestion = ingestion;
        this.idempotency = idempotency;
        this.transaction = transaction;
        this.clock = clock;
    }

    public ManualPostingResult submit(UUID userId, String idempotencyKey, ManualPostingRequest request) {
        validate(request);
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.strip();
        String requestHash = PostingNormalizer.sha256(request.fingerprint());
        if (key != null) {
            Optional<ManualPostingResult> replay = replay(userId, key, requestHash);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        // A link we already hold (from a board or an alert) needs no fetch, which also covers
        // job boards we never fetch ourselves, such as LinkedIn.
        Optional<Posting> known = request.byUrl() ? findByUrl(request.url()) : Optional.empty();
        RawPosting raw = known.isPresent() ? null : toRaw(request);

        try {
            return Objects.requireNonNull(transaction.execute(status -> {
                ManualPostingResult result = known.map(p -> new ManualPostingResult(p, false))
                        .orElseGet(() -> ingest(userId, raw));
                if (key != null) {
                    Instant now = clock.instant();
                    idempotency.save(userId, key,
                            new StoredResponse(requestHash, result.posting().id(), result.created() ? 201 : 200),
                            now, now.minus(REPLAY_WINDOW));
                }
                return result;
            }));
        } catch (DuplicateKeyException e) {
            // A concurrent request with the same key won the race: answer as its replay.
            return replay(userId, key, requestHash).orElseThrow(() -> e);
        }
    }

    private ManualPostingResult ingest(UUID userId, RawPosting raw) {
        IngestOutcome outcome = ingestion.ingestOne(null, raw, userId, true);
        Posting posting = postings.findById(outcome.postingId())
                .orElseThrow(() -> new IllegalStateException("posting " + outcome.postingId() + " vanished"));
        return new ManualPostingResult(posting, outcome.kind() == IngestOutcome.Kind.CREATED);
    }

    private Optional<ManualPostingResult> replay(UUID userId, String key, String requestHash) {
        Optional<StoredResponse> stored = idempotency.find(userId, key, clock.instant().minus(REPLAY_WINDOW));
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        if (!stored.get().requestHash().equals(requestHash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency-key-reused", "Idempotency key reused",
                    "this Idempotency-Key was already used for a different request");
        }
        Posting posting = postings.findById(stored.get().postingId())
                .orElseThrow(() -> ApiException.notFound("Posting", stored.get().postingId()));
        return Optional.of(new ManualPostingResult(posting, stored.get().status() == 201));
    }

    private Optional<Posting> findByUrl(String url) {
        String canonical = PostingNormalizer.applyUrl(url);
        if (canonical == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return postings.findDuplicateCandidates(canonical, canonical, null, now).stream()
                .filter(p -> canonical.equals(p.applyUrl()) || canonical.equals(p.sourceUrl()))
                .min(Comparator.comparing(Posting::firstSeenAt));
    }

    private RawPosting toRaw(ManualPostingRequest request) {
        if (request.byUrl()) {
            return pageReader.read(parseUrl(request.url()));
        }
        PastedText.Parsed parsed = PastedText.parse(request.text(), request.companyName(), request.title(),
                request.applyUrl())
                .orElseThrow(() -> new PageReadException(PageReadException.Reason.UNREADABLE,
                        "no job title found in the text; pass a title"));
        return new RawPosting(ManualSource.SOURCE, ManualSource.textId(request.text()), parsed.companyName(),
                parsed.title(), parsed.location(), parsed.remotePolicy(), request.text().strip(), null, parsed.applyUrl(),
                parsed.deadline(), null, null);
    }

    private static URI parseUrl(String url) {
        try {
            URI uri = new URI(url.strip());
            if (!PostingNormalizer.isHttpUrl(uri.toString()) || uri.getHost() == null) {
                throw invalid("url must be an http(s) link");
            }
            return uri;
        } catch (URISyntaxException e) {
            throw invalid("url is not a valid link");
        }
    }

    private static void validate(ManualPostingRequest request) {
        boolean hasText = request.text() != null && !request.text().isBlank();
        if (request.byUrl() == hasText) {
            throw invalid("send either url or text");
        }
        if (hasText && request.text().length() > MAX_TEXT_CHARS) {
            throw invalid("text is longer than " + MAX_TEXT_CHARS + " characters");
        }
        if (request.applyUrl() != null && !request.applyUrl().isBlank() && !PostingNormalizer.isHttpUrl(request.applyUrl())
                && !request.applyUrl().strip().toLowerCase(java.util.Locale.ROOT).startsWith("mailto:")) {
            throw invalid("applyUrl must be an http(s) or mailto link");
        }
    }

    private static ApiException invalid(String detail) {
        return ApiException.badRequest("invalid-manual-posting", "Invalid manual posting", detail);
    }
}
