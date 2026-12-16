package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.application.port.PostingCatalog;
import com.jobradar.tailoring.application.port.ProfileDirectory;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.TailorTrigger;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.starter.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code POST /cv-versions}: the user asks for a CV for a posting (optionally from a given base CV).
 *
 * <p>The request waits for the run up to {@link TailoringSettings#onDemandTimeout()}; most runs finish
 * well within it. A slower run keeps going on its own thread and the caller gets the PENDING version
 * to poll. With an {@code Idempotency-Key}, a replay within the window returns the version the first
 * request created (in its current state) instead of tailoring again; the key and the PENDING row are
 * committed together, so two concurrent requests with one key cannot both start a run.
 */
public class OnDemandTailoring {

    /**
     * @param completed false when the run is still going (the version is PENDING)
     * @param replayed  true when an earlier request with the same key created the version
     */
    public record Result(CvVersion version, boolean completed, boolean replayed) {}

    private final ProfileDirectory profiles;
    private final PostingCatalog postings;
    private final CvVersionStore versions;
    private final TailorRequestStore requests;
    private final TailoringRunner runner;
    private final Executor executor;
    private final TransactionTemplate tx;
    private final TailoringSettings settings;
    private final Clock clock;

    public OnDemandTailoring(ProfileDirectory profiles, PostingCatalog postings, CvVersionStore versions,
            TailorRequestStore requests, TailoringRunner runner, Executor executor, TransactionTemplate tx,
            TailoringSettings settings, Clock clock) {
        this.profiles = profiles;
        this.postings = postings;
        this.versions = versions;
        this.requests = requests;
        this.runner = runner;
        this.executor = executor;
        this.tx = tx;
        this.settings = settings;
        this.clock = clock;
    }

    public Result tailor(UUID userId, String idempotencyKey, UUID postingId, UUID baseCvId) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.strip();
        String requestHash = sha256(postingId + "|" + baseCvId);
        if (key != null) {
            Optional<Result> replay = replay(userId, key, requestHash);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        Profile profile;
        Posting posting;
        try {
            profile = profiles.find(userId).orElseThrow(() -> ApiException.notFound("Profile", userId));
            posting = postings.find(postingId).orElseThrow(() -> ApiException.notFound("Posting", postingId));
        } catch (DownstreamException e) {
            throw unavailable(e);
        }
        if (baseCvId != null && profile.baseCv(baseCvId).isEmpty()) {
            throw ApiException.notFound("Base CV", baseCvId);
        }
        if (profile.selectableBullets().isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "no-confirmed-bullets", "No confirmed bullets",
                    "confirm at least one bullet in your profile before tailoring a CV");
        }

        CvVersion pending;
        try {
            pending = tx.execute(status -> {
                CvVersion created = runner.createPending(userId, posting, baseCvId, TailorTrigger.ON_DEMAND);
                if (key != null) {
                    Instant now = clock.instant();
                    boolean saved = requests.save(userId, key, new TailorRequestStore.Stored(requestHash, created.id()),
                            now, now.minus(settings.idempotencyWindow()));
                    if (!saved) {
                        throw new DuplicateKeyException("Idempotency-Key " + key + " was taken concurrently");
                    }
                }
                return created;
            });
        } catch (DuplicateKeyException e) {
            // A concurrent request with the same key won the race: our PENDING row was rolled back.
            return replay(userId, key, requestHash).orElseThrow(() -> e);
        }
        return await(pending, profile, posting);
    }

    private Result await(CvVersion pending, Profile profile, Posting posting) {
        CompletableFuture<CvVersion> run = CompletableFuture.supplyAsync(() -> runner.run(pending, profile, posting),
                executor);
        try {
            return new Result(run.get(settings.onDemandTimeout().toMillis(), TimeUnit.MILLISECONDS), true, false);
        } catch (TimeoutException e) {
            // The run goes on and publishes cv.tailored when done; the client polls GET /cv-versions/{id}.
            return new Result(pending, false, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(pending, false, false);
        } catch (ExecutionException e) {
            throw failure(e.getCause());
        }
    }

    private Optional<Result> replay(UUID userId, String key, String requestHash) {
        Optional<TailorRequestStore.Stored> stored = requests.find(userId, key,
                clock.instant().minus(settings.idempotencyWindow()));
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        if (!stored.get().requestHash().equals(requestHash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency-key-reused", "Idempotency key reused",
                    "this Idempotency-Key was already used for a different request");
        }
        CvVersion version = versions.find(stored.get().cvVersionId())
                .orElseThrow(() -> ApiException.notFound("CV version", stored.get().cvVersionId()));
        return Optional.of(new Result(version, true, true));
    }

    /** The run already marked its version FAILED; the caller gets a problem it can act on. */
    private static RuntimeException failure(Throwable cause) {
        return switch (cause) {
            case CvDoesNotFitException e -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "cv-does-not-fit",
                    "CV does not fit on one page", e.getMessage());
            case DownstreamException e -> unavailable(e);
            case CvStorage.StorageException e -> ApiException.unavailable("storage-unavailable", "Storage unavailable",
                    "the PDF could not be stored; try again later");
            case RuntimeException e -> e;
            default -> new IllegalStateException(cause);
        };
    }

    private static ApiException unavailable(DownstreamException e) {
        return ApiException.unavailable("downstream-unavailable", "A service tailoring needs is unavailable",
                e.service() + " is " + e.reason() + "; try again later");
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JVM", e);
        }
    }
}
