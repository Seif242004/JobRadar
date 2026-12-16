package com.jobradar.application.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.application.ContractFixtures;
import com.jobradar.contracts.events.ApplyChannel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Reads profile-service's and ingestion-service's real internal answers (their contract fixtures). */
class UpstreamContractTest {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    @Test
    void profileServicesAnswerGivesTheSenderAndTheDailyCap() {
        var builder = RestClient.builder().baseUrl("http://profile");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://profile/internal/profiles/" + USER))
                .andRespond(withSuccess(ContractFixtures.read("profile-service", "internal-profile.json"),
                        MediaType.APPLICATION_JSON));

        var facts = new ProfileServiceClient(builder.build()).find(USER).orElseThrow();

        assertThat(facts.fullName()).isEqualTo("Nour Hassan");
        assertThat(facts.email()).isEqualTo("nour@example.com");
        assertThat(facts.dailyApplicationCap()).isEqualTo(10);
        assertThat(facts.timezone()).isEqualTo("Africa/Cairo");
    }

    @Test
    void ingestionsAnswerGivesWhereAndHowToApply() {
        var builder = RestClient.builder().baseUrl("http://ingestion");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ingestion/internal/postings/" + POSTING))
                .andRespond(withSuccess(ContractFixtures.read("ingestion-service", "internal-posting.json"),
                        MediaType.APPLICATION_JSON));

        var posting = new IngestionServiceClient(builder.build()).find(POSTING).orElseThrow();

        assertThat(posting.postingId()).isEqualTo(POSTING);
        assertThat(posting.title()).isEqualTo("Junior Backend Engineer");
        assertThat(posting.companyName()).isEqualTo("Instabug");
        assertThat(posting.source()).isEqualTo("greenhouse");
        assertThat(posting.applyChannel()).isEqualTo(ApplyChannel.EMAIL);
        assertThat(posting.applyEmail()).isEqualTo("careers@instabug.com");
        assertThat(posting.applyUrl()).isEqualTo("https://boards.greenhouse.io/instabug/jobs/4021");
        assertThat(posting.closedAt()).isNull();
    }

    @Test
    void theCvPdfIsReadFromTailoringsInternalPath() {
        UUID cvVersion = UUID.randomUUID();
        var builder = RestClient.builder().baseUrl("http://tailoring");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://tailoring/internal/cv-versions/" + cvVersion + "/pdf"))
                .andExpect(header(HttpHeaders.ACCEPT, MediaType.APPLICATION_PDF_VALUE))
                .andRespond(withSuccess(new byte[] {'%', 'P', 'D', 'F'}, MediaType.APPLICATION_PDF));

        assertThat(new TailoringServiceClient(builder.build()).pdf(cvVersion)).startsWith('%', 'P', 'D', 'F');
    }
}
