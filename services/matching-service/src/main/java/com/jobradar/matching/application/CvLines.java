package com.jobradar.matching.application;

import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.BulletStore.PendingBullet;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.WordFit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Matches the CVs of users who have not agreed to the AI with plain words ({@link WordFit}). A run scores
 * many postings for the same few users, so each CV is read from the database once and kept for a while.
 */
@Component
public class CvLines {

    static final Duration KEEP = Duration.ofMinutes(10);
    /** Enough for a busy hour; beyond it, the CVs are read again. */
    static final int MOST = 300;

    private record Kept(List<WordFit.Line> lines, Instant readAt) {}

    private final BulletStore bullets;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, Kept> kept = new ConcurrentHashMap<>();

    public CvLines(BulletStore bullets, Clock clock) {
        this.bullets = bullets;
        this.clock = clock;
    }

    /** The user's lines nearest to the posting, best first. */
    public List<NearBullet> nearest(UUID userId, PostingSnapshot posting, int limit) {
        return WordFit.nearest(posting, of(userId), limit);
    }

    /** Call when the user's lines changed. */
    public void forget(UUID userId) {
        kept.remove(userId);
    }

    private List<WordFit.Line> of(UUID userId) {
        Instant now = clock.instant();
        Kept known = kept.get(userId);
        if (known != null && now.isBefore(known.readAt().plus(KEEP))) {
            return known.lines();
        }
        List<WordFit.Line> lines = bullets.lines(userId).stream().map((PendingBullet b) -> WordFit.Line.of(b.id(), b.text())).toList();
        if (kept.size() >= MOST) {
            kept.values().removeIf(k -> !now.isBefore(k.readAt().plus(KEEP)));
            if (kept.size() >= MOST) {
                kept.clear();
            }
        }
        kept.put(userId, new Kept(lines, now));
        return lines;
    }
}
