package com.jobradar.matching.application.port;

import com.jobradar.matching.domain.NearBullet;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** {@code bullet_embedding}: the user's CV bullets and their vectors. */
public interface BulletStore {

    /** Text hash per bullet id, to tell which bullets changed. */
    Map<UUID, String> hashes(UUID userId);

    /** Inserts or updates a bullet; a changed hash clears its vector so it is embedded again. */
    void upsert(UUID userId, UUID bulletId, String text, String textHash, Instant now);

    /** Removes the user's bullets that are not in {@code keep}. */
    void deleteOthers(UUID userId, Collection<UUID> keep);

    /**
     * Bullets that have no vector, or, when {@code model} is given, a vector of another model.
     *
     * @param model the embedding model in use, or null while only the offline mock answers
     */
    List<PendingBullet> pending(UUID userId, String model);

    /** All of the user's lines, for matching them without vectors. */
    List<PendingBullet> lines(UUID userId);

    void saveEmbedding(UUID bulletId, float[] vector, String model, Instant now);

    /** The user's {@code limit} bullets nearest to the posting's vector, of the same model; empty when either side has none. */
    List<NearBullet> nearest(UUID userId, UUID postingId, int limit);

    /** {@link #nearest} for many users and one posting in one query; users without vectors are missing. */
    Map<UUID, List<NearBullet>> nearestByUser(Collection<UUID> userIds, UUID postingId, int limit);

    /** {@link #nearest} for one user and many postings in one query; postings without a vector are missing. */
    Map<UUID, List<NearBullet>> nearestByPosting(UUID userId, Collection<UUID> postingIds, int limit);

    /** Users with at least one {@link #pending} bullet who agreed that an AI model may read their CV lines. */
    List<UUID> usersWithPending(String model);

    /** Texts of the given bullets, for explanations; missing ids are skipped. */
    Map<UUID, String> texts(UUID userId, Collection<UUID> bulletIds);

    void deleteUser(UUID userId);

    record PendingBullet(UUID id, String text) {}
}
