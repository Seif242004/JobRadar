package com.jobradar.ingestion.infra.web;

import com.jobradar.ingestion.application.port.ApplyLinkProbe;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.RobotsCache;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * Reads an apply page the way the share button reads a pasted link: only public addresses (every
 * redirect hop vetted by {@link UrlGuard}), only where robots.txt allows it, never on the sites that
 * shut programs out ({@link UrlPostingReader#BLOCKED_HOSTS}), at a slow rate per host and with the
 * honest JobRadarBot identity. It never retries and never works around a refusal: anything it cannot
 * read is {@link LinkState#UNKNOWN}.
 *
 * <p>A page counts as gone when it answers 404 or 410, when a board sends it back with
 * {@code error=true} (Greenhouse's answer for a closed job), when its JobPosting data ended more than
 * a day ago, or when the top of its text says so in plain words ("no longer accepting applications",
 * "this job has expired", ...). Script and style content is ignored, so a single-page app's bundled
 * message strings never count.
 */
public class HttpApplyLinkProbe implements ApplyLinkProbe {

    /** Phrases a job page shows when the job has closed, matched in lower case. */
    static final List<String> CLOSED_PHRASES = List.of(
            "no longer accepting applications",
            "not accepting applications anymore",
            "this job is no longer available",
            "this job is no longer open",
            "this job is no longer active",
            "job is no longer available",
            "this position is no longer available",
            "position is no longer available",
            "this posting is no longer available",
            "this job posting is no longer available",
            "this vacancy is no longer available",
            "this role is no longer available",
            "this job has expired",
            "this job posting has expired",
            "this job ad has expired",
            "this position has expired",
            "this listing has expired",
            "this vacancy has expired",
            "this position has been filled",
            "this job has been filled",
            "this role has been filled",
            "applications for this job are closed",
            "applications for this position are closed",
            "applications are now closed",
            "this job is closed",
            "stelle ist nicht mehr verfügbar",
            "stellenanzeige ist nicht mehr verfügbar",
            "stellenangebot ist nicht mehr verfügbar");

    /** Only the top of the page is read for a closed notice, so a list of other jobs further down never counts. */
    static final int TEXT_WINDOW = 6000;
    private static final int MAX_REDIRECTS = 5;
    private static final Duration DEADLINE_GRACE = Duration.ofDays(1);

    private final HttpFetcher http;
    private final HostRateLimiter limiter;
    private final RobotsCache robots;
    private final UrlGuard guard;
    private final Clock clock;
    private final int perMinute;

    /**
     * @param http a fetcher that does not follow redirects by itself, so every hop passes the guard and robots.txt
     */
    public HttpApplyLinkProbe(HttpFetcher http, HostRateLimiter limiter, RobotsCache robots, UrlGuard guard,
            Clock clock, int perMinute) {
        this.http = http;
        this.limiter = limiter;
        this.robots = robots;
        this.guard = guard;
        this.clock = clock;
        this.perMinute = perMinute;
    }

    @Override
    public LinkState check(URI applyUrl) {
        URI current = applyUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!readable(current)) {
                return LinkState.UNKNOWN;
            }
            FetchResponse response;
            try {
                limiter.acquire(current.getHost(), perMinute);
                response = http.get(current);
            } catch (SourceFetchException e) {
                return LinkState.UNKNOWN;
            }
            if (response.isRedirect()) {
                URI next;
                try {
                    next = current.resolve(response.location().strip());
                } catch (IllegalArgumentException e) {
                    return LinkState.UNKNOWN;
                }
                if (closedRedirect(next)) {
                    return LinkState.GONE;
                }
                current = next;
                continue;
            }
            return verdict(response);
        }
        return LinkState.UNKNOWN;
    }

    private boolean readable(URI url) {
        try {
            guard.check(url);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return !UrlPostingReader.blocked(url) && robots.allows(url);
    }

    /** Greenhouse sends a closed job's link back with {@code ?error=true}, SuccessFactors to {@code /errorpage/}. */
    static boolean closedRedirect(URI next) {
        if (next.getPath() != null && next.getPath().startsWith("/errorpage")) {
            return true;
        }
        String query = next.getRawQuery();
        return query != null && ("&" + query.toLowerCase(Locale.ROOT) + "&").contains("&error=true&");
    }

    LinkState verdict(FetchResponse response) {
        int status = response.status();
        if (status == 404 || status == 410) {
            return LinkState.GONE;
        }
        if (!response.isSuccess()) {
            return LinkState.UNKNOWN;
        }
        if (expired(response.body())) {
            return LinkState.GONE;
        }
        return saysClosed(Jsoup.parse(response.body())) ? LinkState.GONE : LinkState.OPEN;
    }

    private boolean expired(String html) {
        Instant deadline = HtmlPostingExtractor.extract(html)
                .map(HtmlPostingExtractor.Extracted::deadline)
                .orElse(null);
        return deadline != null && deadline.plus(DEADLINE_GRACE).isBefore(clock.instant());
    }

    /** Visible text only: {@code text()} leaves out script and style content. */
    static boolean saysClosed(Document doc) {
        String text = doc.body() == null ? "" : doc.body().text();
        String top = text.substring(0, Math.min(text.length(), TEXT_WINDOW)).toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'');
        return CLOSED_PHRASES.stream().anyMatch(top::contains);
    }
}
