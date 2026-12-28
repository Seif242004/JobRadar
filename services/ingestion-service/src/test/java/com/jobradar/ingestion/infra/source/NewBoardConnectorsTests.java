package com.jobradar.ingestion.infra.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.domain.AtsJobRef;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.Fixtures;
import com.jobradar.ingestion.support.Sources;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** SmartRecruiters, Recruitee, Breezy and Personio over their (synthetic) fixtures. */
class NewBoardConnectorsTests {

    @Test
    void smartRecruitersReadsTheListAndEachJobAd() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings?limit=100&offset=0",
                        "smartrecruiters/postings-page.json")
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings/744000012345678",
                        "smartrecruiters/posting-detail.json")
                .on("https://api.smartrecruiters.com/v1/companies/examplecorp/postings/744000012345679",
                        com.jobradar.ingestion.infra.http.FetchResponse.status(404));
        var connector = new SmartRecruitersConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.board("smartrecruiters", "examplecorp", "Example Corp"));

        assertThat(postings).hasSize(2);
        RawPosting java = postings.get(0);
        assertThat(java.source()).isEqualTo("smartrecruiters");
        assertThat(java.title()).isEqualTo("Senior Backend Engineer (Java)");
        assertThat(java.location()).isEqualTo("Cairo, Cairo Governorate, Egypt");
        assertThat(java.remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
        assertThat(java.channelHint()).isEqualTo(ApplyChannel.ATS);
        assertThat(java.applyUrl()).isEqualTo("https://jobs.smartrecruiters.com/examplecorp/744000012345678");
        assertThat(java.description()).contains("payment rails").contains("Kafka").contains("5+ years of Java");
        assertThat(java.postedAt()).isEqualTo(Instant.parse("2026-11-20T09:30:00Z"));
        assertThat(java.jobTypeHint()).isEqualTo("Full-time");
        assertThat(postings.get(1).remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(postings.get(1).description()).isNull();
    }

    @Test
    void smartRecruitersAsksOnlyForTheTextOfWantedJobs() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings?limit=100&offset=0",
                        "smartrecruiters/postings-page.json")
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings/744000012345678",
                        "smartrecruiters/posting-detail.json");
        var connector = new SmartRecruitersConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.of("smartrecruiters:examplecorp", "smartrecruiters",
                java.util.Map.of("boardToken", "examplecorp", "companyName", "Example Corp", "keywords", "backend")));

        assertThat(postings).extracting(RawPosting::title).containsExactly("Senior Backend Engineer (Java)");
        assertThat(http.requested).hasSize(2);
    }

    @Test
    void smartRecruitersCanKeepABoardToOneCountry() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings?limit=100&offset=0&country=eg",
                        "smartrecruiters/postings-page.json")
                .fixture("https://api.smartrecruiters.com/v1/companies/examplecorp/postings/744000012345678",
                        "smartrecruiters/posting-detail.json")
                .on("https://api.smartrecruiters.com/v1/companies/examplecorp/postings/744000012345679",
                        com.jobradar.ingestion.infra.http.FetchResponse.status(404));
        var connector = new SmartRecruitersConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.of("smartrecruiters:examplecorp", "smartrecruiters",
                java.util.Map.of("boardToken", "examplecorp", "companyName", "Example Corp", "country", "EG")));

        assertThat(postings).hasSize(2);
    }

    @Test
    void recruiteeSkipsUnpublishedOffers() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp()
                .fixture("https://samplelabs.recruitee.com/api/offers/", "recruitee/offers.json");
        var connector = new RecruiteeConnector(Fixtures.jsonFetch(http));

        List<RawPosting> postings = connector.fetch(Sources.board("recruitee", "samplelabs", "Sample Labs"));

        assertThat(postings).singleElement().satisfies(p -> {
            assertThat(p.externalId()).isEqualTo("2210001");
            assertThat(p.title()).isEqualTo("Frontend Engineer (React)");
            assertThat(p.location()).isEqualTo("Cairo, Egypt");
            assertThat(p.remotePolicy()).isEqualTo(RemotePolicy.HYBRID);
            assertThat(p.description()).contains("React and TypeScript").contains("3+ years React");
            assertThat(p.applyUrl()).isEqualTo("https://samplelabs.recruitee.com/o/frontend-engineer/c/new");
            assertThat(p.postedAt()).isEqualTo(Instant.parse("2026-11-15T08:00:00Z"));
        });
        assertThat(connector.fetchJob(new AtsJobRef("recruitee", "samplelabs", "2210001"), 0)).isPresent();
    }

    @Test
    void breezyMapsTheBoardFeed() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture("https://samplehr.breezy.hr/json", "breezy/board.json");
        var connector = new BreezyConnector(Fixtures.jsonFetch(http));

        RawPosting devops = connector.fetch(Sources.board("breezy", "samplehr", "Sample HR")).get(0);

        assertThat(devops.title()).isEqualTo("DevOps Engineer");
        assertThat(devops.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
        assertThat(devops.location()).isEqualTo("Remote, Egypt");
        assertThat(devops.applyUrl()).isEqualTo("https://samplehr.breezy.hr/p/a1b2c3d4e5f6-devops-engineer");
        assertThat(devops.jobTypeHint()).isEqualTo("Full-Time");
    }

    @Test
    void personioReadsTheXmlFeed() {
        Fixtures.FakeHttp http = new Fixtures.FakeHttp().fixture("https://samplegmbh.jobs.personio.de/xml", "personio/feed.xml");
        var connector = new PersonioConnector(Fixtures.jsonFetch(http));

        RawPosting ml = connector.fetch(Sources.board("personio", "samplegmbh", "Sample GmbH")).get(0);

        assertThat(ml.externalId()).isEqualTo("1500001");
        assertThat(ml.title()).isEqualTo("Machine Learning Engineer");
        assertThat(ml.location()).isEqualTo("Cairo");
        assertThat(ml.description()).contains("Your mission").contains("PyTorch").contains("MLOps");
        assertThat(ml.applyUrl()).isEqualTo("https://samplegmbh.jobs.personio.de/job/1500001");
        assertThat(ml.postedAt()).isEqualTo(Instant.parse("2026-11-10T07:00:00Z"));
        assertThat(ml.jobTypeHint()).isEqualTo("full-time, permanent");
    }

    @Test
    void aTokenThatIsNotASubdomainIsRefused() {
        var connector = new RecruiteeConnector(Fixtures.jsonFetch(new Fixtures.FakeHttp()));

        assertThatThrownBy(() -> connector.fetch(Sources.board("recruitee", "evil.com/x", "x")))
                .isInstanceOf(SourceFetchException.class);
    }
}
