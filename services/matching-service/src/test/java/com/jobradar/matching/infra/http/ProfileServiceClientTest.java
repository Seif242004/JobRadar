package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ProfileServiceClientTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://profile");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ProfileServiceClient client = new ProfileServiceClient(builder.build());
    private final UUID userId = UUID.randomUUID();
    private final UUID bulletId = UUID.randomUUID();

    @Test
    void theProfileIsMappedToMatchingsOwnModel() {
        server.expect(requestTo("http://profile/internal/profiles/" + userId)).andRespond(withSuccess("""
                {"userId":"%s","preferences":{"roles":["Backend Engineer"],"levels":["entry-level"],
                 "remote":["remote","hybrid"],"jobTypes":["full time"],"maxPostingAgeDays":3,"timezone":"Africa/Cairo",
                 "newField":"ignored"},
                 "bullets":[{"id":"%s","text":"Built an API","tags":["verify"]}],
                 "tracks":[],"watchlist":[{"companyName":"Instabug"},{"companyName":""}]}
                """.formatted(userId, bulletId), MediaType.APPLICATION_JSON));

        var profile = client.find(userId).orElseThrow();

        assertThat(profile.preferences().levels()).containsExactly("ENTRY_LEVEL");
        assertThat(profile.preferences().remote()).containsExactly("REMOTE", "HYBRID");
        assertThat(profile.preferences().jobTypes()).containsExactly("FULL_TIME");
        assertThat(profile.preferences().maxPostingAgeDays()).isEqualTo(3);
        assertThat(profile.bullets()).singleElement().satisfies(b -> assertThat(b.unverified()).isTrue());
        assertThat(profile.watchlist()).containsExactly("Instabug");
    }

    @Test
    void theOlderBooleanRemoteFlagIsStillUnderstood() {
        server.expect(requestTo("http://profile/internal/profiles/" + userId)).andRespond(withSuccess(
                "{\"userId\":\"" + userId + "\",\"preferences\":{\"remote\":false}}", MediaType.APPLICATION_JSON));

        assertThat(client.find(userId).orElseThrow().preferences().remote()).containsExactly("HYBRID", "ONSITE");
    }

    @Test
    void anUnknownUserHasNoProfile() {
        server.expect(requestTo("http://profile/internal/profiles/" + userId)).andRespond(withResourceNotFound());

        assertThat(client.find(userId)).isEmpty();
    }
}
