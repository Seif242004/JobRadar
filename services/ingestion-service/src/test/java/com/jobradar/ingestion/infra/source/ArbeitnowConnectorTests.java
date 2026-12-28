package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ArbeitnowConnectorTests {

    private static final String BASE = "https://www.arbeitnow.com/api/job-board-api";

    private static Fixtures.FakeHttp twoPages() {
        return new Fixtures.FakeHttp()
                .fixture(ArbeitnowConnector.pageUrl(BASE, 1).toString(), "arbeitnow/page-1.json")
                .fixture(ArbeitnowConnector.pageUrl(BASE, 2).toString(), "arbeitnow/page-2-last.json");
    }

    @Test
    void keepsOnlyJobsWhoseTitleOrTagsNameAKeyword() {
        Fixtures.FakeHttp http = twoPages();
        ArbeitnowConnector connector = new ArbeitnowConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.of("arbeitnow:germany-tech", "arbeitnow",
                Map.of("pages", 2, "keywords", "software, data, technology")));

        // The category manager role names none of the keywords and is left out.
        assertThat(postings).extracting(RawPosting::externalId).containsExactly(
                "remote-senior-data-scientist-research-eu-uk-berlin-27639",
                "werkstudent-softwareentwicklung-java-berlin-500001",
                "praktikum-data-engineering-munich-500002");
        assertThat(postings).allSatisfy(p -> {
            assertThat(p.source()).isEqualTo("arbeitnow");
            assertThat(p.applyUrl()).startsWith("https://www.arbeitnow.com/jobs/companies/");
            assertThat(p.description()).contains("Source: Arbeitnow, " + p.applyUrl());
            assertThat(p.postedAt()).isNotNull();
        });
        RawPosting remote = postings.get(0);
        assertThat(remote.companyName()).isEqualTo("Makersite GmbH");
        assertThat(remote.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(remote.jobTypeHint()).isEqualTo("Full-time");
        assertThat(remote.postedAt()).isEqualTo(Instant.ofEpochSecond(1797544291));
        assertThat(remote.description()).doesNotContain("<p>");
        assertThat(postings.get(1).jobTypeHint()).isEqualTo("Part-time");
        assertThat(postings.get(1).remotePolicy()).isEqualTo(RemotePolicy.UNKNOWN);
        assertThat(postings.get(2).jobTypeHint()).isEqualTo("Internship");
        assertThat(http.requested).hasSize(2);
    }

    @Test
    void stopsAtThePageCapAndAtTheLastPage() {
        Fixtures.FakeHttp http = twoPages();
        ArbeitnowConnector connector = new ArbeitnowConnector(Fixtures.jsonFetch(http));

        // Default: one page, everything kept when no keywords are set.
        assertThat(connector.fetch(Sources.of("arbeitnow:all", "arbeitnow", Map.of()))).hasSize(3);
        assertThat(http.requested).hasSize(1);

        // Asking for more pages than exist stops where "next" is null.
        Fixtures.FakeHttp again = twoPages();
        new ArbeitnowConnector(Fixtures.jsonFetch(again))
                .fetch(Sources.of("arbeitnow:all", "arbeitnow", Map.of("pages", 5)));
        assertThat(again.requested).hasSize(2);
    }

    @Test
    void leavesOutTheSitesOwnSentence() {
        String job = "You own the strategy.\nHome categories.";
        for (String sentence : List.of("\nFind more English Speaking Jobs in Germany on Arbeitnow",
                "\n\nFind Jobs in Germany on Arbeitnow.", " Find more jobs on Arbeitnow\n", "")) {
            assertThat(ArbeitnowConnector.withoutPromotion(job + sentence)).isEqualTo(job);
        }
        assertThat(ArbeitnowConnector.withoutPromotion("Find bugs. Fix them.")).isEqualTo("Find bugs. Fix them.");
        // The recorded job that carries it (page 1 of the fixture, no keywords set).
        List<RawPosting> all = new ArbeitnowConnector(Fixtures.jsonFetch(twoPages()))
                .fetch(Sources.of("arbeitnow:all", "arbeitnow", Map.of()));
        assertThat(all).extracting(RawPosting::description).noneMatch(d -> d.contains("on Arbeitnow"));
    }

    @Test
    void readsGermanEmploymentLabels() {
        assertThat(ArbeitnowConnector.jobTypeHint(List.of("Praktikum"))).isEqualTo("Internship");
        assertThat(ArbeitnowConnector.jobTypeHint(List.of("Werkstudent"))).isEqualTo("Part-time");
        assertThat(ArbeitnowConnector.jobTypeHint(List.of("Mid", "fulltime permanent"))).isEqualTo("Full-time");
        assertThat(ArbeitnowConnector.jobTypeHint(List.of("Mid"))).isEqualTo("Mid");
        assertThat(ArbeitnowConnector.jobTypeHint(List.of())).isNull();
    }

    @Test
    void aRemoteJobWrittenInGermanIsForPeopleInGermany() {
        String german = "Wir suchen dich für unser Team und bieten Homeoffice.";
        assertThat(ArbeitnowConnector.place("Remote", german)).isEqualTo("Remote, Germany");
        assertThat(ArbeitnowConnector.place("Homeoffice", german)).isEqualTo("Homeoffice, Germany");
        assertThat(ArbeitnowConnector.place("Remote", german + " Weltweit möglich.")).isEqualTo("Remote");
        assertThat(ArbeitnowConnector.place("Remote job", "We hire worldwide and love bugs.")).isEqualTo("Remote job");
        assertThat(ArbeitnowConnector.place("Berlin", german)).isEqualTo("Berlin");
        assertThat(ArbeitnowConnector.place(null, german)).isNull();
    }
}
