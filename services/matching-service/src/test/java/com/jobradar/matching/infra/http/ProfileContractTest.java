package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.matching.ContractFixtures;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Reads profile-service's real {@code GET /internal/profiles/{userId}} answer (its contract fixture). */
class ProfileContractTest {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://profile");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ProfileServiceClient client = new ProfileServiceClient(builder.build());

    @Test
    void profileServicesAnswerIsMappedToMatchingsModel() {
        respondWith(ContractFixtures.read("profile-service", "internal-profile.json"));

        var profile = client.find(USER).orElseThrow();

        assertThat(profile.userId()).isEqualTo(USER);
        assertThat(profile.preferences().roles()).containsExactly("Backend Engineer");
        assertThat(profile.preferences().levels()).containsExactly("INTERN", "JUNIOR");
        assertThat(profile.preferences().cities()).containsExactly("Cairo");
        assertThat(profile.preferences().remote()).containsExactly("REMOTE", "HYBRID");
        assertThat(profile.preferences().jobTypes()).containsExactly("FULL_TIME", "INTERNSHIP");
        assertThat(profile.preferences().maxPostingAgeDays()).isEqualTo(21);
        assertThat(profile.preferences().excludeKeywords()).containsExactly("senior");
        assertThat(profile.preferences().timezone()).isEqualTo("Africa/Cairo");
        assertThat(profile.bullets()).singleElement().satisfies(b -> {
            assertThat(b.id()).isEqualTo(UUID.fromString("0193e0a0-0000-7000-8000-0000000000b1"));
            assertThat(b.text()).isEqualTo("Built 15+ REST services with Spring Boot.");
            assertThat(b.unverified()).isFalse();
        });
        assertThat(profile.tracks()).singleElement().satisfies(t -> {
            assertThat(t.name()).isEqualTo("Backend");
            assertThat(t.roles()).containsExactly("Backend Engineer");
            assertThat(t.keywords()).containsExactly("java", "spring");
        });
        assertThat(profile.watchlist()).containsExactly("Instabug");
    }

    @Test
    void aPausedTrackIsNotMatched() {
        String paused = ContractFixtures.read("profile-service", "internal-profile.json")
                .replace("\"active\": true", "\"active\": false");
        respondWith(paused);

        assertThat(client.find(USER).orElseThrow().tracks()).isEmpty();
    }

    private void respondWith(String json) {
        server.expect(requestTo("http://profile/internal/profiles/" + USER))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }
}
