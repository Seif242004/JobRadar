package com.jobradar.matching.application;

import com.jobradar.contracts.events.Band;
import com.jobradar.matching.application.MatchView.BulletView;
import com.jobradar.matching.application.port.BulletStore;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.Position;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.matching.application.port.UserProfileStore;
import com.jobradar.matching.domain.BandWindow;
import com.jobradar.matching.domain.Bands;
import com.jobradar.matching.domain.FitLevel;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side. Bands and priorities are computed here, from the injected clock, every time a match is
 * read: a posting that was hot an hour ago may be warm now, and its priority has halved since this morning.
 */
@Service
@Transactional(readOnly = true)
public class MatchQueries {

    private final MatchStore matches;
    private final MatchLookup lookup;
    private final BulletStore bullets;
    private final UserProfileStore users;
    private final Clock clock;

    public MatchQueries(MatchStore matches, MatchLookup lookup, BulletStore bullets, UserProfileStore users, Clock clock) {
        this.matches = matches;
        this.lookup = lookup;
        this.bullets = bullets;
        this.users = users;
        this.clock = clock;
    }

    /** Eligible matches of open postings, by priority, optionally of one band and one track. */
    public CursorPage<MatchView> list(UUID userId, Band band, UUID trackId, String cursor, int limit) {
        return list(userId, MatchFilters.of(band, trackId), cursor, limit);
    }

    /** Eligible matches of open postings, by priority, narrowed by the filters. */
    public CursorPage<MatchView> list(UUID userId, MatchFilters filters, String cursor, int limit) {
        Band band = filters.band();
        if (band == Band.INELIGIBLE) {
            throw ApiException.badRequest("invalid-band", "Invalid band", "band must be HOT, WARM, BACKLOG or DEADLINE");
        }
        Instant now = clock.instant();
        Position after = cursor == null || cursor.isBlank() ? null : decode(cursor);
        // One extra row tells whether a next page exists without a count query.
        List<StoredMatch> rows = matches.list(userId, filters, BandWindow.at(now), after, limit + 1);
        boolean more = rows.size() > limit;
        List<StoredMatch> page = more ? rows.subList(0, limit) : rows;
        String next = more ? encode(Position.of(page.getLast(), filters.sort())) : null;
        return CursorPage.of(page.stream().map(m -> view(m, now, List.of())).toList(), next);
    }

    public MatchView detail(UUID userId, UUID postingId) {
        StoredMatch stored = lookup.find(userId, postingId).orElseThrow(() -> ApiException.notFound("Match", postingId));
        var refs = stored.match().explanation() == null ? List.<MatchExplanation.BulletRef>of()
                : stored.match().explanation().bestBullets();
        Map<UUID, String> texts = bullets.texts(userId, refs.stream().map(MatchExplanation.BulletRef::bulletId).toList());
        List<BulletView> best = refs.stream()
                .filter(r -> texts.containsKey(r.bulletId()))
                .map(r -> new BulletView(r.bulletId(), texts.get(r.bulletId()), r.similarity()))
                .toList();
        return view(stored, clock.instant(), best);
    }

    /** How many of the user's visible matches carry each filter value. */
    public MatchStore.FacetCounts facets(UUID userId) {
        return matches.facetCounts(userId);
    }

    /** Changes whenever anything the lists and counts show for this user changes; see {@link MatchStore#stamp}. */
    public String stamp(UUID userId) {
        return matches.stamp(userId);
    }

    /** How old a job this person still wants to see, or nothing before their profile has arrived here. */
    public OptionalInt ageLimitDays(UUID userId) {
        return users.find(userId).map(u -> OptionalInt.of(u.preferences().maxPostingAgeDays())).orElse(OptionalInt.empty());
    }

    public MatchStats stats(UUID userId) {
        Instant now = clock.instant();
        ZoneId zone = users.find(userId).map(u -> zone(u.preferences().timezone())).orElse(ZoneOffset.UTC);
        Instant startOfDay = LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
        MatchStore.Counts counts = matches.counts(userId, BandWindow.at(now), startOfDay);
        Map<Band, Long> perBand = new EnumMap<>(Band.class);
        for (Band band : List.of(Band.HOT, Band.WARM, Band.BACKLOG, Band.DEADLINE)) {
            perBand.put(band, counts.perBand().getOrDefault(band, 0L));
        }
        Map<FitLevel, Long> perFit = new EnumMap<>(FitLevel.class);
        for (FitLevel level : FitLevel.values()) {
            perFit.put(level, counts.perFit() == null ? 0L : counts.perFit().getOrDefault(level, 0L));
        }
        return new MatchStats(perBand, perFit, counts.newHotToday(), counts.total(), counts.saved(),
                counts.hidden());
    }

    static MatchView view(StoredMatch stored, Instant now, List<BulletView> best) {
        Duration age = stored.posting().age(now);
        Double fit = stored.match().fitScore();
        Band band = stored.match().eligible() ? Bands.classify(age, fit, stored.posting().deadline()) : Band.INELIGIBLE;
        double priority = !stored.match().eligible() || fit == null ? 0 : Bands.priority(fit, age);
        return new MatchView(stored, band, priority, age.toMinutes(), best);
    }

    private static String encode(Position last) {
        return CursorPage.encode(Long.toHexString(Double.doubleToLongBits(last.key())) + ":" + last.postingId());
    }

    private static Position decode(String cursor) {
        String raw = CursorPage.decode(cursor);
        int colon = raw.indexOf(':');
        try {
            double key = Double.longBitsToDouble(Long.parseUnsignedLong(raw.substring(0, colon), 16));
            return new Position(key, UUID.fromString(raw.substring(colon + 1)));
        } catch (RuntimeException e) {
            throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
        }
    }

    private static ZoneId zone(String id) {
        try {
            return ZoneId.of(id);
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }

    /** Current counts per band, the hot ones that arrived today (user's time zone), the total, and what they saved or hid. */
    public record MatchStats(Map<Band, Long> perBand, Map<FitLevel, Long> perFit, long newHotToday, long total,
            long saved, long hidden) {}
}
