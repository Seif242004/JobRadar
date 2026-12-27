package com.jobradar.ingestion.infra.source;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceBlockedException;
import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.ManualSource;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.HostRateLimiter;
import com.jobradar.ingestion.infra.http.HttpFetcher;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.infra.web.HtmlPostingExtractor;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/**
 * Reads a public job board the way a search engine does: its public listing pages or job sitemap,
 * then each job page's own schema.org {@code JobPosting} data. Used for Wuzzuf, Bayt and employers' own career
 * sites, whatever hiring system they run on (SAP SuccessFactors, Avature, Workday, Phenom, Radancy, ...).
 *
 * <p>The rules it keeps, whatever the configuration says:
 * <ul>
 *   <li>Logged out only, under its own name ({@code JobRadarBot}); no cookies, no account.</li>
 *   <li>Every URL is checked against the site's robots.txt first, and skipped when it is disallowed.</li>
 *   <li>Slow: the source's per-minute budget for the host (a few pages a minute), and a cap on job
 *       pages per run; a job page read in the last day is served from memory instead.</li>
 *   <li>A 429, 403 or 503, or a page asking the visitor to prove they are human, pauses the source
 *       ({@link SourceBlockedException}). It is never retried early, through a proxy or in disguise.</li>
 * </ul>
 *
 * <p>Config: {@code listingUrls} (public listing pages, newest first) and/or {@code sitemapUrl} (a
 * sitemap or sitemap index), {@code jobUrlPattern} (regex a job page URL matches), {@code idPattern}
 * (regex whose group 1 is the job's ID in that URL), {@code idPrefix} (put before that ID where several
 * sites share this type and an ID is only unique inside one), optional {@code keywords} (a job URL must contain
 * one of them), {@code maxJobsPerRun} and {@code sitemapInclude} (regex of child sitemaps to open).
 *
 * <p>For a site whose job addresses are only numbers and whose pages carry no job data (Avature), the listing
 * says what the page does not: {@code titlePattern} (regex the text of a job's link must match, which then is
 * the title), {@code location} (what the listing was searched for) and {@code postedPattern} (regex whose
 * group 1 is the page's own posting date, like {@code 11-Dec-2026}).
 *
 * <p>For employers who hire for everything, everywhere: {@code titleWords} (a word of the job's title or address
 * must start with one of these; three letters or fewer must be the whole word), {@code skipWords} (a job whose title or address has one
 * of these whole words is not read, like {@code senior}), {@code country} (for a Phenom search page, which lists
 * the country of each job), {@code titleCut} (regex removed from a page's title, like the site's own name), {@code companyFixed: true} (a site
 * that names itself instead of the employer: {@code companyName} always wins) and
 * {@code closedPattern} (regex that only the page of a closed job matches). {@code rotate: true} reads a
 * different part of a list longer than {@code maxJobsPerRun} on each run, so that all of it is read in turn.
 */
public class PublicBoardConnector implements SourceConnector {

    static final int DEFAULT_MAX_JOBS = 25;
    private static final int MAX_CHILD_SITEMAPS = 4;
    private static final Duration PAGE_CACHE_TTL = Duration.ofHours(24);
    private static final int PAGE_CACHE_MAX = 5_000;
    /** Text that only a human-check or block page carries. */
    private static final List<String> CHALLENGE_MARKERS = List.of(
            "cf-challenge", "challenge-platform", "g-recaptcha", "h-captcha", "hcaptcha.com",
            "verify you are human", "are you a robot", "unusual traffic", "access denied", "just a moment...");

    private static final Pattern SEPARATORS = Pattern.compile("[/_\\-]+");
    private static final DateTimeFormatter PAGE_DATE = DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.ENGLISH);

    /** Asked for alone: Workday answers a request that also takes XML with a pointer for its own script, not the page. */
    private static final String HTML = "text/html";
    private static final String XML = "application/xml, text/xml";

    private record Cached(RawPosting posting, Instant at) {}

    private final String type;
    private final HttpFetcher http;
    private final HostRateLimiter limiter;
    private final RobotsCache robots;
    private final Clock clock;
    private final Map<String, Cached> pages = new ConcurrentHashMap<>();

    /**
     * @param type the source and posting type, for example {@code wuzzuf}
     * @param http a fetcher that does not follow redirects, so every hop is checked against robots.txt
     */
    public PublicBoardConnector(String type, HttpFetcher http, HostRateLimiter limiter, RobotsCache robots, Clock clock) {
        this.type = type;
        this.http = http;
        this.limiter = limiter;
        this.robots = robots;
        this.clock = clock;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        SourceConfig config = source.config();
        Pattern jobUrl = Pattern.compile(config.require("jobUrlPattern"));
        Pattern idPattern = config.string("idPattern") == null ? null : Pattern.compile(config.string("idPattern"));
        List<String> keywords = config.strings("keywords").stream().map(k -> k.toLowerCase(Locale.ROOT)).toList();
        List<String> titleWords = TextFilters.normalised(config.strings("titleWords"));
        List<String> skipWords = TextFilters.normalised(config.strings("skipWords"));
        int max = Math.max(1, config.integer("maxJobsPerRun", DEFAULT_MAX_JOBS));
        int perMinute = source.rateLimitPerMinute();

        Pattern titlePattern = config.string("titlePattern") == null ? null : Pattern.compile(config.string("titlePattern"));

        // Each listing page and the sitemap is tried on its own; a moved page does not lose the others.
        Map<String, String> jobUrls = new LinkedHashMap<>(); // address -> the text of its link, "" from a sitemap
        List<String> failures = new ArrayList<>();
        for (String listing : config.strings("listingUrls")) {
            try {
                fromListing(URI.create(listing), jobUrl, config.string("country"), perMinute)
                        .forEach(jobUrls::putIfAbsent);
            } catch (SourceRateLimitedException e) {
                throw e;
            } catch (SourceFetchException e) {
                failures.add(e.getMessage());
            }
        }
        for (String sitemap : config.strings("sitemapUrl")) {
            try {
                fromSitemap(URI.create(sitemap), jobUrl,
                        Pattern.compile(config.string("sitemapInclude", "job")), perMinute)
                        .forEach(url -> jobUrls.putIfAbsent(url, ""));
            } catch (SourceRateLimitedException e) {
                throw e;
            } catch (SourceFetchException e) {
                failures.add(e.getMessage());
            }
        }
        if (jobUrls.isEmpty() && !failures.isEmpty()) {
            throw new SourceFetchException(String.join("; ", failures));
        }
        List<Map.Entry<String, String>> wanted = new ArrayList<>();
        for (Map.Entry<String, String> link : jobUrls.entrySet()) {
            String said = (link.getKey() + " " + link.getValue()).toLowerCase(Locale.ROOT);
            if ((keywords.isEmpty() || keywords.stream().anyMatch(said::contains))
                    && TextFilters.anyKeyword(asWords(link.getKey()) + " " + link.getValue(), titleWords)
                    && !TextFilters.hasWord(said, skipWords)
                    && (titlePattern == null || titlePattern.matcher(link.getValue()).find())) {
                wanted.add(link);
            }
        }
        if ("true".equalsIgnoreCase(config.string("rotate"))) {
            wanted = thisRunsPart(wanted, max, source.schedule());
        }
        List<RawPosting> postings = new ArrayList<>();
        String unread = null;
        for (Map.Entry<String, String> link : wanted) {
            if (postings.size() >= max) {
                break;
            }
            try {
                readJob(URI.create(link.getKey()), titlePattern == null ? null : link.getValue(), idPattern, config,
                        perMinute).ifPresent(postings::add);
            } catch (SourceRateLimitedException e) {
                if (postings.isEmpty()) {
                    throw e;
                }
                break; // the site wants no more for now: keep what it gave, and ask again on the next run
            } catch (SourceFetchException e) {
                unread = e.getMessage(); // one broken or removed job page does not fail the run
            }
        }
        if (postings.isEmpty() && unread != null) {
            throw new SourceFetchException("no job page could be read; the last one: " + unread);
        }
        evictOld();
        return postings;
    }

    /** An address read as words: ".../job/Cairo/Data-Engineer_12" becomes "job Cairo Data Engineer 12". */
    private static String asWords(String url) {
        return SEPARATORS.matcher(URI.create(url).getPath()).replaceAll(" ");
    }

    /**
     * The part of a long list that is this run's turn. Runs come from a fresh process each hour, so the clock
     * decides: with a run every 12 hours and 60 jobs read 20 at a time, each job comes round every 36 hours.
     */
    private <T> List<T> thisRunsPart(List<T> all, int max, String schedule) {
        int parts = (all.size() + max - 1) / max;
        if (parts < 2) {
            return all;
        }
        long turn = clock.instant().getEpochSecond() / Math.max(3600, period(schedule).toSeconds());
        int from = (int) Math.floorMod(turn, (long) parts) * max;
        return all.subList(from, Math.min(all.size(), from + max));
    }

    /** The schedule's period; a cron expression counts as a day. */
    private static Duration period(String schedule) {
        try {
            return Duration.parse(schedule);
        } catch (DateTimeParseException | NullPointerException e) {
            return Duration.ofDays(1);
        }
    }

    /**
     * Job links on a listing page and their text, in page order (boards list newest first). A card often
     * links the same job twice, once on its title and once on a "Read more": the longer text is the title.
     */
    Map<String, String> fromListing(URI listing, Pattern jobUrl, String country, int perMinute) {
        String body = get(listing, HTML, perMinute).body();
        Map<String, String> found = PhenomListing.jobs(listing, body, country);
        if (!found.isEmpty()) {
            return found;
        }
        Document page = Jsoup.parse(body, listing.toString());
        for (Element link : page.select("a[href]")) {
            String href = stripFragment(link.absUrl("href"));
            if (jobUrl.matcher(href).find()) {
                found.merge(href, link.text().strip(), (a, b) -> b.length() > a.length() ? b : a);
            }
        }
        return found;
    }

    /** Job URLs in a sitemap (or the job sitemaps of an index), most recently modified first. */
    List<String> fromSitemap(URI sitemap, Pattern jobUrl, Pattern include, int perMinute) {
        Document xml = Jsoup.parse(get(sitemap, XML, perMinute).body(), "", Parser.xmlParser());
        if (!xml.select("sitemapindex").isEmpty()) {
            List<String> urls = new ArrayList<>();
            int opened = 0;
            for (Element loc : xml.select("sitemap > loc")) {
                if (opened < MAX_CHILD_SITEMAPS && include.matcher(loc.text()).find()) {
                    opened++;
                    urls.addAll(fromSitemap(URI.create(loc.text().strip()), jobUrl, include, perMinute));
                }
            }
            return urls;
        }
        Map<String, String> byUrl = new LinkedHashMap<>();
        for (Element entry : xml.select("url")) {
            Element loc = entry.selectFirst("loc");
            if (loc != null && jobUrl.matcher(loc.text().strip()).find()) {
                Element lastmod = entry.selectFirst("lastmod");
                byUrl.put(loc.text().strip(), lastmod == null ? "" : lastmod.text().strip());
            }
        }
        return byUrl.entrySet().stream()
                .sorted(Map.Entry.<String, String>comparingByValue(Comparator.reverseOrder()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /** @param listedTitle the title the listing gives, for a page that does not say it reliably; or null */
    private Optional<RawPosting> readJob(URI url, String listedTitle, Pattern idPattern, SourceConfig config,
            int perMinute) {
        Cached cached = pages.get(url.toString());
        if (cached != null && cached.at().isAfter(clock.instant().minus(PAGE_CACHE_TTL))) {
            return Optional.of(cached.posting());
        }
        if (!robots.allows(url)) {
            return Optional.empty();
        }
        FetchResponse page = get(url, HTML, perMinute);
        String closed = config.string("closedPattern");
        if (closed != null && Pattern.compile(closed).matcher(page.body()).find()) {
            return Optional.empty();
        }
        String titleCut = config.string("titleCut");
        Optional<RawPosting> posting = HtmlPostingExtractor.extract(page.body()).map(job -> new RawPosting(
                type,
                config.string("idPrefix", "") + externalId(url.toString(), idPattern),
                // A page without job data names the site, not the employer.
                listedTitle == null && job.companyName() != null
                        && !"true".equalsIgnoreCase(config.string("companyFixed")) ? job.companyName() : config.string("companyName"),
                listedTitle != null ? listedTitle : titleCut == null ? job.title() : job.title().replaceAll(titleCut, "").strip(),
                job.location() != null ? job.location() : config.string("location"),
                job.remotePolicy(),
                job.description(),
                ApplyChannel.WEB,
                url.toString(),
                job.deadline(),
                job.postedAt() != null ? notInFuture(job.postedAt())
                        : postedAt(job.description(), config.string("postedPattern")),
                job.employmentType()));
        posting.ifPresent(p -> pages.put(url.toString(), new Cached(p, clock.instant())));
        return posting;
    }

    /** One site writes day and month the wrong way round; a date still to come is no posting date. */
    private Instant notInFuture(Instant posted) {
        return posted.isAfter(clock.instant().plus(Duration.ofDays(1))) ? null : posted;
    }

    private static Instant postedAt(String text, String pattern) {
        Matcher date = pattern == null || text == null ? null : Pattern.compile(pattern).matcher(text);
        if (date == null || !date.find()) {
            return null;
        }
        try {
            return LocalDate.parse(date.group(1), PAGE_DATE).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * One GET under the site's rules: robots.txt, the per-host budget, and a pause on any refusal.
     * Same-host redirects are followed (each hop re-checked); a redirect elsewhere is not.
     */
    FetchResponse get(URI start, String accept, int perMinute) {
        URI current = start;
        for (int hop = 0; hop < 3; hop++) {
            if (!robots.allows(current)) {
                throw new SourceFetchException(current.getHost() + "'s robots.txt does not allow " + current.getPath());
            }
            limiter.acquire(current.getHost(), perMinute);
            FetchResponse response = http.get(current, Map.of("Accept", accept));
            if (response.status() == 429) {
                throw new SourceRateLimitedException(type, response.retryAfter());
            }
            if (response.status() == 403 || response.status() == 503) {
                throw new SourceBlockedException(type, "HTTP " + response.status());
            }
            if (response.isRedirect()) {
                URI next = current.resolve(response.location().strip());
                if (next.getHost() == null || !next.getHost().equalsIgnoreCase(current.getHost())) {
                    throw new SourceFetchException(type + " redirected off-site from " + current.getPath());
                }
                current = next;
                continue;
            }
            if (!response.isSuccess()) {
                throw new SourceFetchException(type + " answered HTTP " + response.status() + " for " + current.getPath());
            }
            if (looksLikeAChallenge(response.body())) {
                throw new SourceBlockedException(type, "human check");
            }
            return response;
        }
        throw new SourceFetchException(type + " redirected too often from " + start.getPath());
    }

    static boolean looksLikeAChallenge(String body) {
        // A real job page is long and carries job data; a challenge page is short and says so.
        if (body.contains("\"JobPosting\"")) {
            return false;
        }
        String head = body.length() > 20_000 ? body.substring(0, 20_000) : body;
        String lower = head.toLowerCase(Locale.ROOT);
        return CHALLENGE_MARKERS.stream().anyMatch(lower::contains);
    }

    static String externalId(String url, Pattern idPattern) {
        if (idPattern != null) {
            Matcher matcher = idPattern.matcher(url);
            if (matcher.find() && matcher.groupCount() >= 1) {
                return matcher.group(1);
            }
        }
        return ManualSource.urlId(url);
    }

    private static String stripFragment(String url) {
        int hash = url.indexOf('#');
        return hash < 0 ? url : url.substring(0, hash);
    }

    private void evictOld() {
        Instant cutoff = clock.instant().minus(PAGE_CACHE_TTL);
        pages.entrySet().removeIf(e -> e.getValue().at().isBefore(cutoff));
        if (pages.size() > PAGE_CACHE_MAX) {
            pages.clear();
        }
    }
}
