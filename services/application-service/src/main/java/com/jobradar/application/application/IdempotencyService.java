package com.jobradar.application.application;

import com.jobradar.application.application.port.IdempotencyStore;
import com.jobradar.application.application.port.IdempotencyStore.Entry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * {@code Idempotency-Key} support (docs/v2/06-api-contracts.md): the first response to a key is stored
 * and replayed for 24 hours. This is the client-facing half of "never double-send"; the send ledger is
 * the half that holds even without a key.
 */
@Service
public class IdempotencyService {

    /** A response to store and replay, in the shape the HTTP layer produced it. */
    public record Response(int status, String body) {}

    private final IdempotencyStore store;
    private final ApplicationSettings settings;
    private final Clock clock;

    public IdempotencyService(IdempotencyStore store, ApplicationSettings settings, Clock clock) {
        this.store = store;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Runs {@code action} once per (user, key). A replay with the same request returns the stored response;
     * the same key on a different request, or while the first is still running, is a 409.
     *
     * @param request a stable description of the request (method, path, body) that the key must match
     */
    public Response once(UUID userId, String key, String request, Supplier<Response> action) {
        String hash = sha256(request);
        Instant now = clock.instant();
        if (!store.begin(userId, key, hash, now)) {
            Optional<Entry> existing = store.find(userId, key);
            if (existing.isPresent() && existing.get().createdAt().isBefore(now.minus(settings.idempotencyTtl()))) {
                // An expired key starts over, as if it were new.
                store.release(userId, key);
                return once(userId, key, request, action);
            }
            Entry entry = existing.orElseThrow(Problems::idempotencyInProgress);
            if (!entry.requestHash().equals(hash)) {
                throw Problems.idempotencyMismatch();
            }
            if (entry.status() == null) {
                throw Problems.idempotencyInProgress();
            }
            return new Response(entry.status(), entry.body());
        }
        Response response;
        try {
            response = action.get();
        } catch (RuntimeException e) {
            // An error response is not stored: the client may fix the cause and retry with the same key.
            store.release(userId, key);
            throw e;
        }
        store.complete(userId, key, response.status(), response.body());
        return response;
    }

    public int purgeExpired() {
        return store.purgeOlderThan(clock.instant().minus(settings.idempotencyTtl()));
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
