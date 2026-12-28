package com.jobradar.tailoring.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.BulletStatus;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ProfileServiceClientTest {

    private static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    private static final String URL = "http://profile/internal/profiles/" + USER;

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://profile");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ProfileServiceClient client = new ProfileServiceClient(builder.build());

    @Test
    void mapsTheInternalProfileView() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess("""
                {"userId":"%s","preferences":{"aiConsent":true},"unknownField":1,
                 "header":{"fullName":"Jane Doe","headline":"Student","email":"jane@example.com",
                   "links":[{"label":"GitHub","url":"https://github.com/jane"}],
                   "education":[{"school":"GUC","degree":"B.Sc.","start":"2021","end":"2026","details":null}],
                   "groups":[{"name":"Acme","dates":"2025","subtitle":"Intern"}]},
                 "bullets":[
                   {"id":"00000000-0000-0000-0000-0000000000e1","section":"Experience","group":"Acme",
                    "text":"Built APIs","skills":["Java"],"priority":9,"position":4,"status":"active"},
                   {"id":"00000000-0000-0000-0000-0000000000e2","section":"projects","text":"No status"},
                   {"section":"experience","text":"no id is skipped"}],
                 "baseCvs":[{"id":"00000000-0000-0000-0000-0000000000c1","name":"Backend",
                   "bulletIds":["00000000-0000-0000-0000-0000000000e1"]}],
                 "tracks":[{"id":"00000000-0000-0000-0000-0000000000d1","name":"Backend","roles":["Backend"],
                   "keywords":["java"],"baseCvId":"00000000-0000-0000-0000-0000000000c1"}]}
                """.formatted(USER), MediaType.APPLICATION_JSON));

        Profile profile = client.find(USER).orElseThrow();

        assertThat(profile.header().fullName()).isEqualTo("Jane Doe");
        assertThat(profile.header().links()).singleElement().satisfies(l -> assertThat(l.url())
                .isEqualTo("https://github.com/jane"));
        assertThat(profile.bullets()).hasSize(2);
        assertThat(profile.aiConsent()).isTrue();
        ProfileBullet first = profile.bullets().getFirst();
        assertThat(first.section()).isEqualTo(BulletSection.EXPERIENCE);
        assertThat(first.priority()).isEqualTo(5);
        assertThat(first.position()).isEqualTo(4);
        assertThat(first.status()).isEqualTo(BulletStatus.ACTIVE);
        ProfileBullet second = profile.bullets().get(1);
        // A bullet without a status is never treated as confirmed.
        assertThat(second.status()).isEqualTo(BulletStatus.DRAFT);
        assertThat(second.priority()).isEqualTo(3);
        assertThat(second.position()).isEqualTo(1);
        assertThat(profile.selectableBullets()).containsExactly(first);
        assertThat(profile.baseCvs()).singleElement().satisfies(cv -> assertThat(cv.bulletIds())
                .containsExactly(first.id()));
        assertThat(profile.tracks()).singleElement().satisfies(t -> assertThat(t.active()).isTrue());
        server.verify();
    }

    @Test
    void aMissingProfileIsEmptyNotAnError() {
        server.expect(requestTo(URL)).andRespond(withResourceNotFound());
        assertThat(client.find(USER)).isEmpty();
    }

    @Test
    void anUnavailableServiceIsADownstreamFailure() {
        server.expect(requestTo(URL)).andRespond(withServiceUnavailable());
        assertThatThrownBy(() -> client.find(USER)).isInstanceOfSatisfying(DownstreamException.class, e -> {
            assertThat(e.service()).isEqualTo("profile-service");
            assertThat(e.reason()).isEqualTo(DownstreamException.UNAVAILABLE);
        });
    }
}
