package com.jobradar.matching.api;

import com.jobradar.matching.application.MatchQueries;
import com.jobradar.matching.application.port.MatchFilters;
import com.jobradar.starter.web.CursorPage;
import com.jobradar.starter.web.OpeningPart;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The radar's list and the counts on its tiles as part of opening the app: {@code GET /matches} with the
 * radar's limits, and {@code GET /matches/stats}. The browser names the tag of the list it still has; while
 * that is current the answer is only the tag, and neither list nor counts are read. A browser that does not know
 * the person's age limit yet gets the list for the one stored here, and is told which that was.
 */
@Component
class MatchOpening implements OpeningPart {

    /** What the radar asks for: enough to fill the scope and the short lists under it. */
    static final int LIMIT = 100;
    /** The radar's limit for someone without one. */
    static final int DEFAULT_DAYS = 21;

    private final MatchQueries queries;
    private final MatchCaching caching;
    private final Clock clock;

    MatchOpening(MatchQueries queries, MatchCaching caching, Clock clock) {
        this.queries = queries;
        this.caching = caching;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "matches";
    }

    @Override
    public Map<String, Object> read(Request request) {
        int days = Math.clamp(request.postedWithinDays() == OWN_LIMIT
                ? queries.ageLimitDays(request.userId()).orElse(DEFAULT_DAYS) : request.postedWithinDays(), 1, 365);
        String tag = caching.openingTag(request.userId(), days);
        if (tag.equals(request.seen())) {
            return Map.of("matchesTag", tag, "matchesDays", days);
        }
        var page = queries.list(request.userId(), MatchFilters.postedSince(clock.instant().minus(Duration.ofDays(days))),
                null, LIMIT);
        return Map.of(
                "matchesTag", tag,
                "matchesDays", days,
                "matches", CursorPage.of(page.items().stream().map(MatchResponses::summary).toList(), page.nextCursor()),
                "stats", MatchResponses.stats(queries.stats(request.userId())));
    }
}
