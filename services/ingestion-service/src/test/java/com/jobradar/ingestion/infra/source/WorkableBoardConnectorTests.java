package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.infra.http.FetchResponse;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Fixtures are real widget responses recorded on 2026-11-11 (see fixtures/README.md). */
class WorkableBoardConnectorTests {

    private static final String BOARD = "https://apply.workable.com/api/v1/widget/accounts/foodics?details=true";
    private static final String QUIET = "https://apply.workable.com/api/v1/widget/accounts/moneyfellows?details=true";
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-11T09:00:00Z"), ZoneOffset.UTC);

    private final Fixtures.FakeHttp http = new Fixtures.FakeHttp()
            .fixture(BOARD, "workable/board-foodics.json")
            .fixture(QUIET, "workable/board-moneyfellows-empty.json");

    private List<RawPosting> fetch(Clock clock, String token, String company) {
        return new WorkableBoardConnector(Fixtures.jsonFetch(http), clock)
                .fetch(Sources.board("workable-board", token, company));
    }

    private List<RawPosting> foodics() {
        return fetch(NOW, "foodics", "Foodics");
    }

    private static RawPosting byTitle(List<RawPosting> postings, String title) {
        return postings.stream().filter(p -> p.title().equals(title)).findFirst().orElseThrow();
    }

    @Test
    void mapsABoard() {
        List<RawPosting> postings = foodics();

        // 4 entries: the Senior Sales Executive posting is listed once per city.
        assertThat(postings).hasSize(3);
        RawPosting support = byTitle(postings, "Customer Support Specialist");
        assertThat(support.source()).isEqualTo("workable-board");
        assertThat(support.externalId()).isEqualTo("foodics:78090B0EF3");
        assertThat(support.companyName()).isEqualTo("Foodics");
        assertThat(support.location()).isEqualTo("Cairo, Egypt");
        assertThat(support.remotePolicy()).isNull();
        assertThat(support.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(support.applyUrl()).isEqualTo("https://apply.workable.com/j/78090B0EF3");
        assertThat(support.description()).contains("We Are Foodics!").doesNotContain("<p>", "<strong>");
        // published_on is a date before today: start of that day is the safe bound.
        assertThat(support.postedAt()).isEqualTo(Instant.parse("2026-10-05T00:00:00Z"));
    }

    @Test
    void foldsAPostingListedPerCityIntoOne() {
        RawPosting sales = byTitle(foodics(), "Senior Sales Executive");

        assertThat(sales.location()).isEqualTo("Dubai, United Arab Emirates; Abu Dhabi, United Arab Emirates");
        assertThat(sales.externalId()).isEqualTo("foodics:1A5DCA6E6E");
    }

    @Test
    void telecommutingMeansRemote() {
        RawPosting remote = byTitle(foodics(), "Junior AI Forward Engineer, Foodics Online");

        assertThat(remote.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(remote.location()).isEqualTo("Amman, Jordan");
    }

    @Test
    void aPostingDatedTodayHasNoPostedAtSoItIsFreshOnFirstSighting() {
        Clock onPublishDay = Clock.fixed(Instant.parse("2026-10-05T09:00:00Z"), ZoneOffset.UTC);

        assertThat(byTitle(fetch(onPublishDay, "foodics", "Foodics"), "Customer Support Specialist").postedAt()).isNull();
    }

    @Test
    void anEmptyBoardYieldsNothing() {
        assertThat(fetch(NOW, "moneyfellows", "MoneyFellows")).isEmpty();
        assertThat(http.requested).containsExactly(QUIET);
    }

    @Test
    void aRateLimitStopsTheRunInsteadOfHammeringTheHost() {
        http.on(BOARD, new FetchResponse(429, "error code: 1015", Duration.ofSeconds(23351)));

        assertThatThrownBy(this::foodics)
                .isInstanceOfSatisfying(SourceRateLimitedException.class, e -> assertThat(e.retryAfter()).hasSeconds(23351));
        assertThat(http.requested).containsExactly(BOARD);
    }

    @Test
    void aBoardThatDoesNotExistFailsItsRun() {
        http.on(BOARD, new FetchResponse(404, "", null));

        assertThatThrownBy(this::foodics).isInstanceOf(SourceFetchException.class);
    }
}
