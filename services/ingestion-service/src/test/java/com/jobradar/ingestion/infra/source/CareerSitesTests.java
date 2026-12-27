package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.JsonFetch;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Employers' own career sites, in the shape each hiring system answered on 2026-12-27; the jobs are invented. */
class CareerSitesTests {

    private static final Instant NOW = Instant.parse("2026-12-27T18:00:00Z");
    private static final String SITE = "https://careers.example.com";

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .on(SITE + "/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /search-jobs/\n"));

    private PublicBoardConnector at(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new PublicBoardConnector("careers", http, Fixtures.noWaitLimiter(),
                new RobotsCache(http, Fixtures.noWaitLimiter(), clock, Duration.ofHours(1), 60), clock);
    }

    private static SourceDefinition source(Map<String, Object> config) {
        Map<String, Object> all = new HashMap<>(Map.of("companyName", "Example", "idPrefix", "example:",
                "titleWords", "software, engineer, data, ai", "skipWords", "senior, manager"));
        all.putAll(config);
        return new SourceDefinition("careers:example", "careers", Sources.of("k", "careers", all).config(), true, "PT12H",
                0, null, null);
    }

    private static FetchResponse job(String title, String posted) {
        return FetchResponse.ok("""
                <html><script type="application/ld+json">{"@type":"JobPosting","title":"%s","datePosted":"%s",
                "description":"Build things in Cairo.","hiringOrganization":{"name":"Example"},
                "jobLocation":{"address":{"addressLocality":"Cairo","addressCountry":"EG"}}}</script></html>
                """.formatted(title, posted));
    }

    @Test
    void readsAPhenomSearchPageKeepingJobsInTheCountryThatFit() {
        String search = SITE + "/us/en/search-results?keywords=Egypt";
        http.on(search, FetchResponse.ok("""
                        <script>var phApp = {}; phApp.ddo = {"siteConfig":{"a":1},"eagerLoadRefineSearch":{"status":200,
                        "totalHits":4,"data":{"jobs":[
                        {"jobId":"R-1","title":"Data Engineer","country":"Egypt","multi_category":["IT"]},
                        {"jobId":"R-2","title":"Senior Data Engineer","country":"Egypt"},
                        {"jobId":"R-3","title":"Data Engineer","country":"Hungary"},
                        {"jobId":"R-4","title":"Warehouse Operator","country":"Egypt"}]}}}; phApp.more = {"x":[1]};</script>
                        """))
                .on(SITE + "/us/en/job/R-1", job("Data Engineer", "2026-12-20"));

        List<RawPosting> postings = at(NOW).fetch(source(Map.of("listingUrls", search, "country", "Egypt",
                "jobUrlPattern", "/job/[^/]+$", "idPattern", "/job/([^/]+)$")));

        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.externalId()).isEqualTo("example:R-1");
            assertThat(p.title()).isEqualTo("Data Engineer");
            assertThat(p.location()).isEqualTo("Cairo, Egypt");
            assertThat(p.applyUrl()).isEqualTo(SITE + "/us/en/job/R-1");
        });
        assertThat(http.requested).doesNotContain(SITE + "/us/en/job/R-2", SITE + "/us/en/job/R-4");
    }

    @Test
    void aLongListIsReadInTurnsUntilAllOfItIsRead() {
        StringBuilder sitemap = new StringBuilder("<urlset>");
        for (int i = 0; i < 5; i++) {
            String url = SITE + "/job/Cairo---ETIC/Data-Engineer_" + i + "WD";
            sitemap.append("<url><loc>").append(url).append("</loc></url>");
            http.on(url, job("Data Engineer " + i, "2026-12-20"));
        }
        http.on(SITE + "/siteMap.xml", FetchResponse.ok(sitemap + "</urlset>"));
        SourceDefinition source = source(Map.of("sitemapUrl", SITE + "/siteMap.xml", "jobUrlPattern", "/job/Cairo[^/]*/",
                "idPattern", "_(\\w+?)(?:-\\d+)?$", "maxJobsPerRun", 2, "rotate", true));

        TreeSet<String> read = new TreeSet<>();
        for (int run = 0; run < 3; run++) {
            List<RawPosting> postings = at(NOW.plus(Duration.ofHours(12L * run))).fetch(source);
            assertThat(postings).hasSizeBetween(1, 2);
            postings.forEach(p -> read.add(p.externalId()));
        }

        assertThat(read).containsExactly("example:0WD", "example:1WD", "example:2WD", "example:3WD", "example:4WD");
    }

    @Test
    void aSiteThatWantsNoMoreKeepsWhatItGave() {
        http.on(SITE + "/siteMap.xml", FetchResponse.ok("<urlset><url><loc>" + SITE + "/job/Cairo/Data-Engineer_1</loc></url>"
                        + "<url><loc>" + SITE + "/job/Cairo/AI-Engineer_2</loc></url></urlset>"))
                .on(SITE + "/job/Cairo/Data-Engineer_1", job("Data Engineer", "2026-12-20"))
                .on(SITE + "/job/Cairo/AI-Engineer_2", new FetchResponse(429, "", null, null));
        Map<String, Object> config = Map.of("sitemapUrl", SITE + "/siteMap.xml", "jobUrlPattern", "/job/Cairo/",
                "idPattern", "_(\\d+)$");

        assertThat(at(NOW).fetch(source(config))).extracting(RawPosting::externalId).containsExactly("example:1");

        http.on(SITE + "/job/Cairo/Data-Engineer_1", new FetchResponse(429, "", null, null));
        assertThatThrownBy(() -> at(NOW).fetch(source(config))).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void leavesOutClosedJobsAndTidiesTitlesOnASiteWithoutJobData() {
        String open = SITE + "/careers/opportunities/ai-engineer-egypt/";
        String closed = SITE + "/careers/opportunities/data-engineer-egypt/";
        http.on(SITE + "/sitemap.xml", FetchResponse.ok("<urlset><url><loc>" + open + "</loc></url><url><loc>" + closed
                        + "</loc></url></urlset>"))
                .on(open, FetchResponse.ok("<meta property='og:title' content='AI Engineer - Egypt | Example Development'>"
                        + "<main><h1>AI Engineer</h1><p>Train models in Cairo.</p></main>"))
                .on(closed, FetchResponse.ok("<h1 class='closed-positions-page-header'>Data Engineer - Now Closed!</h1>"));

        List<RawPosting> postings = at(NOW).fetch(source(Map.of("sitemapUrl", SITE + "/sitemap.xml",
                "jobUrlPattern", "/opportunities/", "idPattern", "/opportunities/([a-z-]+)/$", "location", "Cairo, Egypt",
                "titleCut", "(?i)\\s*-\\s*egypt\\s*\\|.*$", "closedPattern", "Now Closed")));

        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.title()).isEqualTo("AI Engineer");
            assertThat(p.companyName()).isEqualTo("Example");
            assertThat(p.location()).isEqualTo("Cairo, Egypt");
            assertThat(p.description()).contains("Train models in Cairo.");
        });
    }

    @Test
    void takesTheTextFromThePageWhenTheJobDataHasNoneAndIgnoresAPostingDateStillToCome() {
        String url = SITE + "/job/Egypt-Data-Engineer/7";
        http.on(SITE + "/list", FetchResponse.ok("<a href='/job/Egypt-Data-Engineer/7'>Data Engineer</a>"))
                .on(url, FetchResponse.ok("""
                        <script type="application/ld+json">{"@type":"JobPosting","title":"Data Engineer",
                        "datePosted":"2027-02-01"}</script><main><p>You will move data.</p></main>"""));

        assertThat(at(NOW).fetch(source(Map.of("listingUrls", SITE + "/list", "jobUrlPattern", "/job/", "location", "Egypt"))))
                .singleElement().satisfies(p -> {
                    assertThat(p.description()).contains("You will move data.");
                    assertThat(p.postedAt()).isNull();
                });
    }

    @Test
    void readsTheJobSearchOfDxc() {
        http.on("https://jobsapi-internal.m-cloud.io/robots.txt", new FetchResponse(404, "", null, null))
                .on(MCloudConnector.API + "?Organization=2492&Limit=100&offset=1&facet%5B%5D=primary_country%3AEG", FetchResponse.ok("""
                        {"totalHits":2,"queryResult":[
                        {"clientid":"515","title":"Junior Software Engineer","primary_city":"Cairo","compliment":"Egypt",
                        "description":"<p>Write Java.</p>","employment_type":"Full time","close_date":null,
                        "open_date":"2026-12-23T00:00:00Z","url":"https://careers.dxc.com/job/2390/junior-software-engineer/"},
                        {"clientid":"516","title":"Lead Technical Architect","primary_city":"Cairo","compliment":"Egypt",
                        "url":"https://careers.dxc.com/job/2391/lead/"}]}"""));
        MCloudConnector connector = new MCloudConnector(
                new JsonFetch(http, Fixtures.noWaitLimiter(), JsonMapper.builder().build()),
                new RobotsCache(http, Fixtures.noWaitLimiter(), Clock.systemUTC(), Duration.ofHours(1), 60));

        assertThat(connector.fetch(Sources.of("mcloud:dxc", "mcloud", Map.of("organization", 2492, "companyName", "DXC Technology",
                "keywords", "software, technical", "skipWords", "senior, lead")))).singleElement().satisfies(p -> {
            assertThat(p.externalId()).isEqualTo("2492:515");
            assertThat(p.location()).isEqualTo("Cairo, Egypt");
            assertThat(p.description()).isEqualTo("Write Java.");
            assertThat(p.applyUrl()).isEqualTo("https://careers.dxc.com/job/2390/junior-software-engineer/");
            assertThat(p.postedAt()).isEqualTo(Instant.parse("2026-12-23T00:00:00Z"));
        });
    }

    @Test
    void saysSoWhenNoJobPageCouldBeRead() {
        http.on(SITE + "/siteMap.xml", FetchResponse.ok("<urlset><url><loc>" + SITE
                        + "/job/Cairo/Data-Engineer_1</loc></url></urlset>"))
                .on(SITE + "/job/Cairo/Data-Engineer_1", new FetchResponse(500, "", null, null));

        assertThatThrownBy(() -> at(NOW).fetch(source(Map.of("sitemapUrl", SITE + "/siteMap.xml", "jobUrlPattern", "/job/Cairo/"))))
                .hasMessageContaining("no job page could be read").hasMessageContaining("HTTP 500");
    }

    @Test
    void readsAnOracleRecruitingSite() {
        String host = "https://example.oraclecloud.com";
        String api = host + "/hcmRestApi/resources/latest/";
        http.on(host + "/robots.txt", new FetchResponse(404, "", null, null))
                .on(api + "recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber=CX_1"
                        + ",keyword=Egypt,limit=100,sortBy=POSTING_DATES_DESC", FetchResponse.ok("""
                        {"items":[{"TotalJobsCount":4,"requisitionList":[
                        {"Id":"10","Title":"Cloud Engineer &amp; FreshGrad","PrimaryLocation":"CAIRO, Egypt","PrimaryLocationCountry":"EG","WorkplaceTypeCode":"ORA_HYBRID"},
                        {"Id":"11","Title":"Cloud Engineer","PrimaryLocation":"Tangier, Morocco","PrimaryLocationCountry":"MA"},
                        {"Id":"12","Title":"Senior Cloud Engineer","PrimaryLocation":"CAIRO, Egypt","PrimaryLocationCountry":"EG"},
                        {"Id":"13","Title":"Chef","PrimaryLocation":"CAIRO, Egypt","PrimaryLocationCountry":"EG"}]}]}"""))
                .on(api + "recruitingCEJobRequisitionDetails?onlyData=true&expand=all&finder=ById;Id=%2210%22,siteNumber=CX_1",
                        FetchResponse.ok("""
                        {"items":[{"Id":"10","ExternalPostedStartDate":"2026-12-17T17:29:19+00:00","JobSchedule":"Full time",
                        "ExternalDescriptionStr":"<p>Move companies to the cloud.</p>","ExternalQualificationsStr":"<ul><li>Java</li></ul>"}]}"""));
        OracleRecruitingConnector connector = new OracleRecruitingConnector(
                new JsonFetch(http, Fixtures.noWaitLimiter(), JsonMapper.builder().build()),
                new RobotsCache(http, Fixtures.noWaitLimiter(), Clock.systemUTC(), Duration.ofHours(1), 60));

        List<RawPosting> postings = connector.fetch(Sources.of("oracle:example", "oracle", Map.of("host", "example.oraclecloud.com",
                "site", "CX_1", "companyName", "Example", "keywords", "engineer", "skipWords", "senior")));

        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.externalId()).isEqualTo("cx_1@example.oraclecloud.com:10");
            assertThat(p.title()).isEqualTo("Cloud Engineer & FreshGrad");
            assertThat(p.location()).isEqualTo("CAIRO, Egypt");
            assertThat(p.description()).contains("Move companies to the cloud.", "Java");
            assertThat(p.applyUrl()).isEqualTo(host + "/hcmUI/CandidateExperience/en/sites/CX_1/job/10");
            assertThat(p.postedAt()).isEqualTo(Instant.parse("2026-12-17T17:29:19Z"));
        });
    }
}
