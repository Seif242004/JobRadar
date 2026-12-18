package com.jobradar.ingestion.infra.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.CareersBoard;
import com.jobradar.ingestion.application.port.CareersPage;
import com.jobradar.ingestion.application.port.CompanySite;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.application.port.PageReadException.Reason;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.ManualSource;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.infra.http.RobotsCache;
import com.jobradar.ingestion.infra.source.AtsJobSource;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Fixtures.FakeHttp;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class UrlPostingReaderTests {

    private static final String JOB_PAGE = "<html><head><meta property=\"og:site_name\" content=\"Acme\"></head>"
            + "<body><main><h1>Backend Engineer</h1><p>Java and Postgres in Cairo.</p></main></body></html>";

    private final FakeHttp http = new FakeHttp();
    private final List<AtsJobRef> atsCalls = new ArrayList<>();
    private final AtsJobSource greenhouse = new AtsJobSource() {
        @Override
        public String atsType() {
            return "greenhouse";
        }

        @Override
        public Optional<RawPosting> fetchJob(AtsJobRef ref, int perMinute) {
            atsCalls.add(ref);
            return ref.jobId().equals("1")
                    ? Optional.of(new RawPosting("greenhouse", "gitlab:1", "GitLab", "Backend Engineer", "Remote", null,
                            "desc", ApplyChannel.ATS, "https://job-boards.greenhouse.io/gitlab/jobs/1", null, null, null))
                    : Optional.empty();
        }
    };

    private UrlPostingReader reader(UrlGuard guard) {
        RobotsCache robots = new RobotsCache(http, Fixtures.noWaitLimiter(), Clock.systemUTC(), Duration.ofHours(1), 0);
        return new UrlPostingReader(http, Fixtures.noWaitLimiter(), robots, List.of(greenhouse), 0, guard);
    }

    private final UrlPostingReader reader = reader(UrlGuard.ALLOW_ALL);

    @Test
    void aCareersPageLeadsToTheAtsBoardItEmbeds() {
        http.on("https://careem.com/robots.txt", FetchResponse.status(404));
        http.on("https://careem.com/careers", FetchResponse.ok(
                "<html><body><div id=\"grnhse_app\"></div>"
                        + "<script src=\"https://boards.greenhouse.io/embed/job_board/js?for=careem\"></script></body></html>"));

        assertThat(reader.findBoard(URI.create("https://careem.com/careers")))
                .contains(new CareersBoard("greenhouse", "careem"));
    }

    @Test
    void aBoardLinkIsRecognisedWithoutFetchingAndUnknownAtsAreNotTracked() {
        assertThat(reader.findBoard(URI.create("https://job-boards.greenhouse.io/gitlab")))
                .contains(new CareersBoard("greenhouse", "gitlab"));
        // Lever has no reader in this test, so its board cannot be tracked.
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com/jobs", FetchResponse.ok("<a href=\"https://jobs.lever.co/acme\">Jobs</a>"));
        assertThat(reader.findBoard(URI.create("https://acme.com/jobs"))).isEmpty();
    }

    @Test
    void aCareersPageWithNoBoardStillGivesItsContactAddresses() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com/join", FetchResponse.ok(
                "<h1>Join us</h1><p>We hire interns every summer.</p>"
                        + "<a href=\"mailto:careers@acme.com?subject=Internship\">Send us your CV</a>"));

        CareersPage page = reader.inspectCareersPage(URI.create("https://acme.com/join"));

        assertThat(page.board()).isEmpty();
        assertThat(page.contactEmails()).containsExactly("careers@acme.com");
    }

    @Test
    void aCompanySiteIsReadOnceThroughRobotsAndJobBoardsAreNot() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com", FetchResponse.ok(
                "<title>Acme</title><meta name=\"description\" content=\"Clinic software.\">"));

        CompanySite site = reader.readCompanySite(URI.create("https://acme.com"));

        assertThat(site.name()).isEqualTo("Acme");
        assertThat(site.description()).isEqualTo("Clinic software.");
        assertReason(() -> reader.readCompanySite(URI.create("https://www.linkedin.com/company/acme")),
                Reason.BLOCKED_HOST);
        http.on("https://closed.com/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /"));
        assertReason(() -> reader.readCompanySite(URI.create("https://closed.com/")), Reason.ROBOTS_DISALLOWED);
    }

    @Test
    void aMailtoLinkTheTextDropsIsKeptOnThePosting() {
        assertThat(UrlPostingReader.withContacts("Build APIs.", "<a href=\"mailto:jobs@acme.com\">Apply</a>"))
                .isEqualTo("Build APIs.\n\nContact: jobs@acme.com");
        assertThat(UrlPostingReader.withContacts("Mail jobs@acme.com", "<a href=\"mailto:jobs@acme.com\">x</a>"))
                .isEqualTo("Mail jobs@acme.com");
        assertThat(UrlPostingReader.withContacts("Build APIs.", "<p>no address</p>")).isEqualTo("Build APIs.");
    }

    @Test
    void trackingStillHonoursTheBlockedHostsAndRobots() {
        assertThatThrownBy(() -> reader.findBoard(URI.create("https://www.linkedin.com/company/acme/jobs")))
                .isInstanceOfSatisfying(PageReadException.class, e -> assertThat(e.reason()).isEqualTo(Reason.BLOCKED_HOST));
    }

    @Test
    void aCompanyPageIsReadAndKeyedByItsCanonicalUrl() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com/careers/backend", FetchResponse.ok(JOB_PAGE));

        RawPosting raw = reader.read(URI.create("https://acme.com/careers/backend"));

        assertThat(raw.source()).isEqualTo(ManualSource.SOURCE);
        assertThat(raw.externalId()).isEqualTo(ManualSource.urlId("https://acme.com/careers/backend"));
        assertThat(raw.title()).isEqualTo("Backend Engineer");
        assertThat(raw.companyName()).isEqualTo("Acme");
        assertThat(raw.applyUrl()).isEqualTo("https://acme.com/careers/backend");
    }

    @Test
    void aKnownAtsJobLinkIsReadThroughTheAtsApi() {
        RawPosting raw = reader.read(URI.create("https://job-boards.greenhouse.io/gitlab/jobs/1?gh_src=abc"));

        assertThat(raw.source()).isEqualTo("greenhouse");
        assertThat(raw.externalId()).isEqualTo("gitlab:1");
        assertThat(atsCalls).containsExactly(new AtsJobRef("greenhouse", "gitlab", "1"));
        assertThat(http.requested).isEmpty();
    }

    @Test
    void aClosedAtsJobIsUnreadable() {
        assertReason(() -> reader.read(URI.create("https://boards.greenhouse.io/gitlab/jobs/2")), Reason.UNREADABLE);
    }

    @Test
    void jobBoardsAreNeverFetched() {
        assertReason(() -> reader.read(URI.create("https://www.linkedin.com/jobs/view/1")), Reason.BLOCKED_HOST);
        assertReason(() -> reader.read(URI.create("https://eg.indeed.com/viewjob?jk=abc")), Reason.BLOCKED_HOST);
        assertThat(UrlPostingReader.blocked(URI.create("https://jobs.lever.co/acme/1"))).isFalse();
        assertThat(http.requested).isEmpty();
    }

    @Test
    void robotsTxtIsRespected() {
        http.on("https://acme.com/robots.txt", FetchResponse.ok("User-agent: *\nDisallow: /careers\n"));

        assertReason(() -> reader.read(URI.create("https://acme.com/careers/backend")), Reason.ROBOTS_DISALLOWED);
        assertThat(http.requested).containsExactly("https://acme.com/robots.txt");
    }

    @Test
    void everyRedirectHopIsVetted() {
        http.on("https://short.example/robots.txt", FetchResponse.status(404));
        http.on("https://short.example/x", new FetchResponse(301, "", null, "https://www.linkedin.com/jobs/view/1"));

        assertReason(() -> reader.read(URI.create("https://short.example/x")), Reason.BLOCKED_HOST);
    }

    @Test
    void redirectsAreFollowedToThePage() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com/j/1", new FetchResponse(302, "", null, "/careers/backend"));
        http.on("https://acme.com/careers/backend", FetchResponse.ok(JOB_PAGE));

        assertThat(reader.read(URI.create("https://acme.com/j/1")).title()).isEqualTo("Backend Engineer");
    }

    @Test
    void privateAddressesAreRefusedByTheGuard() {
        UrlPostingReader guarded = reader(UrlGuard.PUBLIC_ONLY);

        assertReason(() -> guarded.read(URI.create("http://127.0.0.1/admin")), Reason.BLOCKED_HOST);
        assertReason(() -> guarded.read(URI.create("http://169.254.169.254/latest/meta-data")), Reason.BLOCKED_HOST);
        assertThat(http.requested).isEmpty();
    }

    @Test
    void errorsAndEmptyPagesAreReported() {
        http.on("https://acme.com/robots.txt", FetchResponse.status(404));
        http.on("https://acme.com/gone", FetchResponse.status(410));
        http.on("https://acme.com/blank", FetchResponse.ok("<html><body><p>nothing</p></body></html>"));

        assertReason(() -> reader.read(URI.create("https://acme.com/gone")), Reason.UNREACHABLE);
        assertReason(() -> reader.read(URI.create("https://acme.com/blank")), Reason.UNREADABLE);
    }

    private static void assertReason(Runnable call, Reason reason) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(PageReadException.class,
                e -> assertThat(e.reason()).isEqualTo(reason));
    }
}
