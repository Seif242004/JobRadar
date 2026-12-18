package com.jobradar.ingestion.infra.web;

import com.jobradar.ingestion.application.port.CareersBoard;
import com.jobradar.ingestion.application.port.CareersPage;
import com.jobradar.ingestion.application.port.CompanySite;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.application.port.PageReadException.Reason;
import com.jobradar.ingestion.application.port.PostingPageReader;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.AtsBoard;
import com.jobradar.ingestion.domain.AtsDetector;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.ContactEmails;
import com.jobradar.ingestion.domain.ManualSource;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.infra.source.AtsJobSource;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns a pasted job link into a posting. A known ATS job link is read through that ATS's public
 * API and stored under the ATS's own source and ID, so the board's next run recognises it. Any
 * other page is fetched once, if robots.txt allows it, and read with {@link HtmlPostingExtractor}.
 * Job boards that shut crawlers out (LinkedIn) are never fetched: the user pastes the text instead.
 */
public class UrlPostingReader implements PostingPageReader {

    /**
     * Job boards whose pages are never fetched by a program, because their robots.txt or terms shut
     * crawlers out. Wuzzuf and Bayt are not listed: their job pages are read when robots.txt allows it.
     */
    static final List<String> BLOCKED_HOSTS = List.of(
            "linkedin.com", "indeed.com", "glassdoor.com", "naukrigulf.com", "forasna.com");

    private final HttpFetcher http;
    private final HostRateLimiter limiter;
    private final RobotsCache robots;
    private final Map<String, AtsJobSource> atsByType;
    private final int perMinute;
    private final UrlGuard guard;

    /** Redirects followed before a page is given up on. */
    private static final int MAX_REDIRECTS = 5;

    /**
     * @param http a fetcher that does not follow redirects by itself, so every hop passes the guard
     *             and robots.txt
     */
    public UrlPostingReader(HttpFetcher http, HostRateLimiter limiter, RobotsCache robots, List<AtsJobSource> ats,
            int perMinute, UrlGuard guard) {
        this.http = http;
        this.guard = guard;
        this.limiter = limiter;
        this.robots = robots;
        this.atsByType = ats.stream().collect(Collectors.toUnmodifiableMap(AtsJobSource::atsType, Function.identity()));
        this.perMinute = perMinute;
    }

    @Override
    public RawPosting read(URI url) {
        if (blocked(url)) {
            throw new PageReadException(Reason.BLOCKED_HOST,
                    url.getHost() + " does not allow automated reading; paste the posting text instead");
        }
        var ref = AtsDetector.detectJob(url.toString());
        if (ref.isPresent() && atsByType.containsKey(ref.get().atsType())) {
            return fromAts(ref.get());
        }
        return fromPage(url);
    }

    @Override
    public Optional<CareersBoard> findBoard(URI careersPage) {
        return inspectCareersPage(careersPage).board();
    }

    @Override
    public CareersPage inspectCareersPage(URI careersPage) {
        if (blocked(careersPage)) {
            throw new PageReadException(Reason.BLOCKED_HOST,
                    careersPage.getHost() + " does not allow automated reading; paste the posting text instead");
        }
        // A board link needs no fetch: the connector reads the ATS's job API, not this page.
        Optional<CareersBoard> direct = AtsDetector.detect(careersPage.toString()).flatMap(this::trackable);
        if (direct.isPresent()) {
            return new CareersPage(direct, List.of());
        }
        FetchResponse page = fetchFollowingRedirects(careersPage);
        if (!page.isSuccess()) {
            throw new PageReadException(Reason.UNREACHABLE, careersPage.getHost() + " answered HTTP " + page.status());
        }
        return new CareersPage(AtsDetector.detect(page.body()).flatMap(this::trackable),
                ContactEmails.inHtml(page.body()));
    }

    /**
     * Reads a company's own site once, through the same guard, robots.txt check and rate limit as a
     * pasted job link. Job boards that shut crawlers out are never fetched.
     */
    @Override
    public CompanySite readCompanySite(URI site) {
        if (blocked(site)) {
            throw new PageReadException(Reason.BLOCKED_HOST, site.getHost() + " does not allow automated reading");
        }
        FetchResponse page = fetchFollowingRedirects(site);
        if (!page.isSuccess()) {
            throw new PageReadException(Reason.UNREACHABLE, site.getHost() + " answered HTTP " + page.status());
        }
        return CompanySiteExtractor.extract(site.toString(), page.body());
    }

    /** Only boards a connector can read; a Workday site, for one, has no connector yet. */
    private Optional<CareersBoard> trackable(AtsBoard board) {
        AtsJobSource source = atsByType.get(board.atsType());
        if (source == null) {
            return Optional.empty();
        }
        String type = source instanceof SourceConnector connector ? connector.type() : source.atsType();
        return Optional.of(new CareersBoard(type, board.boardToken()));
    }

    private RawPosting fromAts(AtsJobRef ref) {
        try {
            return atsByType.get(ref.atsType()).fetchJob(ref, perMinute)
                    .orElseThrow(() -> new PageReadException(Reason.UNREADABLE,
                            ref.atsType() + " has no open job " + ref.jobId() + " on board " + ref.boardToken()));
        } catch (SourceFetchException e) {
            throw new PageReadException(Reason.UNREACHABLE, ref.atsType() + " could not be read: " + e.getMessage());
        }
    }

    private RawPosting fromPage(URI url) {
        FetchResponse page = fetchFollowingRedirects(url);
        if (!page.isSuccess()) {
            throw new PageReadException(Reason.UNREACHABLE, url.getHost() + " answered HTTP " + page.status());
        }
        HtmlPostingExtractor.Extracted job = HtmlPostingExtractor.extract(page.body())
                .orElseThrow(() -> new PageReadException(Reason.UNREADABLE, "the page holds no job posting we can read"));
        return new RawPosting(ManualSource.SOURCE, ManualSource.urlId(url.toString()), job.companyName(), job.title(),
                job.location(), job.remotePolicy(), withContacts(job.description(), page.body()), null, url.toString(),
                job.deadline(),
                job.postedAt(), job.employmentType());
    }

    /**
     * Keeps the addresses of {@code mailto:} links ("Send us your CV") that turning the page into
     * text would drop, so the posting still shows how to apply by e-mail.
     */
    static String withContacts(String description, String html) {
        String text = description == null ? "" : description;
        List<String> missing = ContactEmails.inHtml(html).stream()
                .filter(a -> !text.toLowerCase(Locale.ROOT).contains(a))
                .toList();
        if (missing.isEmpty()) {
            return description;
        }
        return (text.isBlank() ? "" : text.strip() + "\n\n") + "Contact: " + String.join(", ", missing);
    }

    private FetchResponse fetchFollowingRedirects(URI start) {
        URI current = start;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            vet(current);
            FetchResponse response;
            try {
                limiter.acquire(current.getHost(), perMinute);
                response = http.get(current);
            } catch (SourceFetchException e) {
                throw new PageReadException(Reason.UNREACHABLE, current.getHost() + " could not be reached");
            }
            if (!response.isRedirect()) {
                return response;
            }
            try {
                current = current.resolve(response.location().strip());
            } catch (IllegalArgumentException e) {
                throw new PageReadException(Reason.UNREACHABLE, current.getHost() + " sent a broken redirect");
            }
        }
        throw new PageReadException(Reason.UNREACHABLE, start.getHost() + " redirects too often");
    }

    private void vet(URI url) {
        try {
            guard.check(url);
        } catch (IllegalArgumentException e) {
            throw new PageReadException(Reason.BLOCKED_HOST, e.getMessage());
        }
        if (blocked(url)) {
            throw new PageReadException(Reason.BLOCKED_HOST,
                    url.getHost() + " does not allow automated reading; paste the posting text instead");
        }
        if (!robots.allows(url)) {
            throw new PageReadException(Reason.ROBOTS_DISALLOWED,
                    url.getHost() + "'s robots.txt does not allow reading this page");
        }
    }

    public static boolean blocked(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        return host.isEmpty() || BLOCKED_HOSTS.stream().anyMatch(b -> host.equals(b) || host.endsWith("." + b));
    }
}
