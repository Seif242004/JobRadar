package com.jobradar.tailoring.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.tailoring.ContractFixtures;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.BulletStatus;
import com.jobradar.tailoring.domain.profile.CvHeader;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Reads profile-service's and ingestion-service's real internal answers (their contract fixtures). */
class UpstreamContractTest {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final UUID BULLET = UUID.fromString("0193e0a0-0000-7000-8000-0000000000b1");
    private static final UUID BASE_CV = UUID.fromString("0193e0a0-0000-7000-8000-0000000000c1");
    private static final UUID TRACK = UUID.fromString("0193e0a0-0000-7000-8000-0000000000d1");
    private static final UUID POSTING = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    @Test
    void profileServicesAnswerGivesEverythingACvNeeds() {
        var builder = RestClient.builder().baseUrl("http://profile");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://profile/internal/profiles/" + USER))
                .andRespond(withSuccess(ContractFixtures.read("profile-service", "internal-profile.json"),
                        MediaType.APPLICATION_JSON));

        var profile = new ProfileServiceClient(builder.build()).find(USER).orElseThrow();

        CvHeader header = profile.header();
        assertThat(header.fullName()).isEqualTo("Nour Hassan");
        assertThat(header.email()).isEqualTo("nour@example.com");
        assertThat(header.links()).containsExactly(new CvHeader.Link("GitHub", "https://github.com/example"));
        assertThat(header.education()).containsExactly(
                new CvHeader.Education("Cairo University", "BSc Computer Science", "2022", "2026", null));
        assertThat(header.languages()).containsExactly("Arabic", "English");
        assertThat(header.groups()).containsExactly(
                new CvHeader.GroupDetail("Acme - Backend Intern", "Jun 2025 - Sep 2025", "Payments team"));
        assertThat(profile.bullets()).singleElement().satisfies(b -> {
            assertThat(b.id()).isEqualTo(BULLET);
            assertThat(b.section()).isEqualTo(BulletSection.EXPERIENCE);
            assertThat(b.group()).isEqualTo("Acme - Backend Intern");
            assertThat(b.skills()).containsExactly("Spring Boot");
            assertThat(b.priority()).isEqualTo(3);
            assertThat(b.position()).isZero();
            assertThat(b.status()).isEqualTo(BulletStatus.ACTIVE);
            assertThat(b.updatedAt()).isEqualTo(Instant.parse("2026-12-16T10:00:00Z"));
        });
        assertThat(profile.baseCvs()).singleElement().satisfies(cv -> {
            assertThat(cv.id()).isEqualTo(BASE_CV);
            assertThat(cv.trackId()).isEqualTo(TRACK);
            assertThat(cv.bulletIds()).containsExactly(BULLET);
        });
        assertThat(profile.tracks()).singleElement().satisfies(t -> {
            assertThat(t.baseCvId()).isEqualTo(BASE_CV);
            assertThat(t.active()).isTrue();
            assertThat(t.keywords()).containsExactly("java", "spring");
        });
    }

    @Test
    void ingestionsAnswerGivesThePostingToTailorFor() {
        var builder = RestClient.builder().baseUrl("http://ingestion");
        MockRestServiceServer.bindTo(builder).build()
                .expect(requestTo("http://ingestion/internal/postings/" + POSTING))
                .andRespond(withSuccess(ContractFixtures.read("ingestion-service", "internal-posting.json"),
                        MediaType.APPLICATION_JSON));

        var posting = new IngestionServiceClient(builder.build()).find(POSTING).orElseThrow();

        assertThat(posting.title()).isEqualTo("Junior Backend Engineer");
        assertThat(posting.companyName()).isEqualTo("Instabug");
        assertThat(posting.location()).isEqualTo("Cairo, Egypt");
        assertThat(posting.description()).startsWith("Build Java and Spring Boot services.");
        assertThat(posting.closed()).isFalse();
    }
}
