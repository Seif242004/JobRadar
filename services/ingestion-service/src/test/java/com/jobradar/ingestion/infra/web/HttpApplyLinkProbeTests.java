package com.jobradar.ingestion.infra.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.application.port.ApplyLinkProbe.LinkState;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Fixtures.FakeHttp;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class HttpApplyLinkProbeTests {

    private static final String URL = "https://acme.example/jobs/1";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

    private final FakeHttp http = new FakeHttp();
    private final HttpApplyLinkProbe probe = probe(UrlGuard.ALLOW_ALL);

    private HttpApplyLinkProbe probe(UrlGuard guard) {
        RobotsCache robots = new RobotsCache(http, Fixtures.noWaitLimiter(), CLOCK, Duration.ofHours(1), 0);
        return new HttpApplyLinkProbe(http, Fixtures.noWaitLimiter(), robots, guard, CLOCK, 0);
    }

    private LinkState check(String url) {
        return probe.check(URI.create(url));
    }

    private void page(String body) {
        http.on("https://acme.example/robots.txt", FetchResponse.status(404));
        http.on(URL, FetchResponse.ok(body));
    }

    @Test
    void anOrdinaryJobPageIsOpen() {
        page("<html><body><h1>Backend Engineer</h1><p>Apply now. Java in Cairo.</p></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.OPEN);
    }

    @Test
    void notFoundAndGoneAreClosed() {
        http.on("https://acme.example/robots.txt", FetchResponse.status(404));
        http.on(URL, FetchResponse.status(404));
        http.on("https://acme.example/jobs/2", FetchResponse.status(410));

        assertThat(check(URL)).isEqualTo(LinkState.GONE);
        assertThat(check("https://acme.example/jobs/2")).isEqualTo(LinkState.GONE);
    }

    @Test
    void aClosedNoticeAtTheTopOfThePageIsClosed() {
        page("<html><body><div class=banner>This job is no longer accepting applications.</div>"
                + "<h1>Backend Engineer</h1></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.GONE);
    }

    @Test
    void curlyApostrophesAndCaseDoNotHideANotice() {
        page("<html><body><p>Sorry, THIS POSITION HAS BEEN FILLED.</p></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.GONE);
    }

    @Test
    void wordsInsideScriptsDoNotCount() {
        page("<html><body><div id=app></div><script>var t={closed:\"This job has expired\"}</script>"
                + "<p>Backend Engineer, apply below.</p></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.OPEN);
    }

    @Test
    void aNoticeFarDownThePageDoesNotCount() {
        String filler = "Lots of text about the team and the role. ".repeat(200);
        page("<html><body><h1>Backend Engineer</h1><p>" + filler + "</p>"
                + "<aside>Older job: this job has expired</aside></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.OPEN);
    }

    @Test
    void jobPostingDataThatEndedIsClosed() {
        page("<html><head><script type=\"application/ld+json\">{\"@type\":\"JobPosting\",\"title\":\"Engineer\","
                + "\"validThrough\":\"2026-12-01T00:00:00Z\"}</script></head><body><h1>Engineer</h1></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.GONE);
    }

    @Test
    void jobPostingDataStillValidIsOpen() {
        page("<html><head><script type=\"application/ld+json\">{\"@type\":\"JobPosting\",\"title\":\"Engineer\","
                + "\"validThrough\":\"2027-01-31T00:00:00Z\"}</script></head><body><h1>Engineer</h1></body></html>");
        assertThat(check(URL)).isEqualTo(LinkState.OPEN);
    }

    @Test
    void greenhouseSendingTheLinkBackWithAnErrorIsClosed() {
        http.on("https://job-boards.greenhouse.io/robots.txt", FetchResponse.status(404));
        http.on("https://job-boards.greenhouse.io/acme/jobs/1",
                new FetchResponse(302, "", null, "https://job-boards.greenhouse.io/acme?error=true"));
        assertThat(check("https://job-boards.greenhouse.io/acme/jobs/1")).isEqualTo(LinkState.GONE);
    }

    @Test
    void successFactorsSendingTheLinkToItsErrorPageIsClosed() {
        http.on("https://careers.acme.example/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /error\n"));
        http.on("https://careers.acme.example/job/Cairo-Engineer/1/",
                new FetchResponse(302, "", null, "/errorpage/?errortype=Exception"));
        assertThat(check("https://careers.acme.example/job/Cairo-Engineer/1/")).isEqualTo(LinkState.GONE);
    }

    @Test
    void anOrdinaryRedirectIsFollowed() {
        http.on("https://acme.example/robots.txt", FetchResponse.status(404));
        http.on("https://acme.example/j/1", new FetchResponse(301, "", null, "/jobs/1"));
        http.on(URL, FetchResponse.ok("<html><body><h1>Engineer</h1></body></html>"));
        assertThat(check("https://acme.example/j/1")).isEqualTo(LinkState.OPEN);
    }

    @Test
    void refusalsAndErrorsSayNothing() {
        http.on("https://acme.example/robots.txt", FetchResponse.status(404));
        http.on(URL, FetchResponse.status(403));
        http.on("https://acme.example/jobs/2", FetchResponse.status(429));
        http.on("https://acme.example/jobs/3", FetchResponse.status(503));

        assertThat(check(URL)).isEqualTo(LinkState.UNKNOWN);
        assertThat(check("https://acme.example/jobs/2")).isEqualTo(LinkState.UNKNOWN);
        assertThat(check("https://acme.example/jobs/3")).isEqualTo(LinkState.UNKNOWN);
        // No fixture: the fake throws as a timeout would.
        assertThat(check("https://acme.example/jobs/4")).isEqualTo(LinkState.UNKNOWN);
    }

    @Test
    void robotsTxtThatSaysNoMeansThePageIsNeverFetched() {
        http.on("https://acme.example/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /jobs/\n"));
        assertThat(check(URL)).isEqualTo(LinkState.UNKNOWN);
        assertThat(http.requested).doesNotContain(URL);
    }

    @Test
    void sitesThatShutProgramsOutAndPrivateAddressesAreNeverFetched() {
        assertThat(check("https://www.linkedin.com/jobs/view/1")).isEqualTo(LinkState.UNKNOWN);
        HttpApplyLinkProbe guarded = probe(url -> {
            throw new IllegalArgumentException("private");
        });
        assertThat(guarded.check(URI.create(URL))).isEqualTo(LinkState.UNKNOWN);
        assertThat(http.requested).isEmpty();
    }
}
