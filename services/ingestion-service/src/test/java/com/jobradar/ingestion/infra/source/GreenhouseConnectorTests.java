package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Ported from v1; fixtures are real board responses (see fixtures/README.md). */
class GreenhouseConnectorTests {

    private static final String GITLAB = "https://boards-api.greenhouse.io/v1/boards/gitlab/jobs?content=true";
    private static final String CANONICAL = "https://boards-api.greenhouse.io/v1/boards/canonical/jobs?content=true";
    private static final String GONE = "https://boards-api.greenhouse.io/v1/boards/gone/jobs?content=true";

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .fixture(GITLAB, "greenhouse/gitlab.json")
            .fixture(CANONICAL, "greenhouse/canonical.json")
            .on(GONE, new FetchResponse(404, Fixtures.read("greenhouse/unknown-board-404.json"), null));

    private final GreenhouseConnector connector = new GreenhouseConnector(Fixtures.jsonFetch(http));

    private List<RawPosting> fetch(String token, String company) {
        return connector.fetch(Sources.board("greenhouse", token, company));
    }

    @Test
    void mapsARecordedBoard() {
        List<RawPosting> postings = fetch("gitlab", "GitLab");

        assertThat(postings).hasSize(3);
        RawPosting backend = postings.get(2);
        assertThat(backend.source()).isEqualTo("greenhouse");
        assertThat(backend.externalId()).isEqualTo("gitlab:8771512002");
        assertThat(backend.companyName()).isEqualTo("GitLab");
        assertThat(backend.title()).isEqualTo("Backend Engineer, GitLab Orbit");
        assertThat(backend.location()).isEqualTo("Remote, Canada; Remote, United States");
        assertThat(backend.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(backend.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(backend.applyUrl()).isEqualTo("https://job-boards.greenhouse.io/gitlab/jobs/8771512002");
        assertThat(backend.deadline()).isNull();
        // first_published 2026-10-23T18:47:07-04:00
        assertThat(backend.postedAt()).isEqualTo(Instant.parse("2026-10-23T22:47:07Z"));
    }

    @Test
    void descriptionIsPlainTextWithoutMarkupOrEntities() {
        assertThat(fetch("gitlab", "GitLab").get(0).description())
                .startsWith("GitLab is the intelligent orchestration platform for DevSecOps.")
                .doesNotContain("<", "&lt;", "&quot;", "&nbsp;", "&amp;");
    }

    @Test
    void usesTheConfiguredCompanyNameAndLeavesRemotePolicyOpenWhenTheLocationDoesNotSayRemote() {
        RawPosting posting = fetch("canonical", "Canonical Ltd").stream()
                .filter(p -> p.externalId().equals("canonical:4124053"))
                .findFirst()
                .orElseThrow();

        assertThat(posting.companyName()).isEqualTo("Canonical Ltd");
        assertThat(posting.location()).isEqualTo("Home based - EMEA");
        assertThat(posting.remotePolicy()).isNull();
        assertThat(posting.postedAt()).isEqualTo(Instant.parse("2022-05-16T13:23:22Z"));
    }

    @Test
    void aBoardThatNoLongerExistsFailsItsRun() {
        // v1 skipped such a board inside one run of all boards; in v2 each board is its own source,
        // so the failure shows on that source's run history and no other board is affected.
        assertThatThrownBy(() -> fetch("gone", "Gone"))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("404");
        assertThat(http.requested).containsExactly(GONE);
    }

    @Test
    void makesOneRequestPerRunAndListsTheWholeBoard() {
        assertThat(fetch("gitlab", "GitLab")).hasSize(3);
        assertThat(http.requested).containsExactly(GITLAB);
        assertThat(connector.completeListing()).isTrue();
    }

    @Test
    void aRateLimitStopsTheRun() {
        http.on(GITLAB, new FetchResponse(429, "", Duration.ofSeconds(120)));

        assertThatThrownBy(() -> fetch("gitlab", "GitLab"))
                .isInstanceOfSatisfying(SourceRateLimitedException.class, e -> assertThat(e.retryAfter()).hasSeconds(120));
        assertThat(http.requested).containsExactly(GITLAB);
    }

    @Test
    void readsOneJobForAPastedLink() {
        String job = Fixtures.read("greenhouse/gitlab.json");
        // The single-job endpoint answers with one element of the board's "jobs" array.
        http.on("https://boards-api.greenhouse.io/v1/boards/gitlab/jobs/8771512002",
                FetchResponse.ok(lastJob(job)));

        RawPosting posting = connector.fetchJob(new AtsJobRef("greenhouse", "gitlab", "8771512002"), 0).orElseThrow();

        assertThat(posting.externalId()).isEqualTo("gitlab:8771512002");
        assertThat(posting.title()).isEqualTo("Backend Engineer, GitLab Orbit");
    }

    @Test
    void anUnknownJobIsEmpty() {
        http.on("https://boards-api.greenhouse.io/v1/boards/gitlab/jobs/1", FetchResponse.status(404));

        assertThat(connector.fetchJob(new AtsJobRef("greenhouse", "gitlab", "1"), 0)).isEmpty();
    }

    /** The last job object of a board response, as the single-job endpoint returns it. */
    private static String lastJob(String board) {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var jobs = json.readTree(board).path("jobs");
        return jobs.get(jobs.size() - 1).toString();
    }

    @Test
    void aBoardOnTheEuInstanceIsReadFromTheSameAddress() {
        Fixtures.FakeHttp euHttp = new Fixtures.FakeHttp()
                .fixture("https://boards-api.greenhouse.io/v1/boards/gitlab/jobs?content=true", "greenhouse/gitlab.json");
        var eu = new GreenhouseConnector(Fixtures.jsonFetch(euHttp));

        List<RawPosting> postings = eu.fetch(Sources.of("greenhouse:gitlab", "greenhouse",
                java.util.Map.of("boardToken", "gitlab", "companyName", "GitLab")));

        assertThat(postings).hasSize(3);
        assertThat(postings.get(2).externalId()).isEqualTo("gitlab:8771512002");
    }

    @Test
    void keywordsKeepOnlyTheTitlesThatNameOne() {
        Fixtures.FakeHttp board = new Fixtures.FakeHttp()
                .fixture("https://boards-api.greenhouse.io/v1/boards/gitlab/jobs?content=true", "greenhouse/gitlab.json");

        List<String> all = titles(board, "");
        List<String> kept = titles(board, "engineer");

        assertThat(kept).isNotEmpty().hasSizeLessThan(all.size()).allMatch(t -> t.contains("Engineer"));
    }

    private static List<String> titles(Fixtures.FakeHttp http, String keywords) {
        return new GreenhouseConnector(Fixtures.jsonFetch(http)).fetch(Sources.of("greenhouse:gitlab", "greenhouse",
                java.util.Map.of("boardToken", "gitlab", "keywords", keywords))).stream().map(RawPosting::title).toList();
    }
}
