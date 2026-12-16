package com.jobradar.application.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.application.application.port.ProfileDirectory;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** {@code GET /internal/profiles/{userId}} on profile-service (docs/v2/16-internal-apis.md). */
public class ProfileServiceClient implements ProfileDirectory {

    static final String SERVICE = "profile-service";

    private final RestClient http;

    public ProfileServiceClient(RestClient http) {
        this.http = http;
    }

    @Override
    public Optional<ProfileFacts> find(UUID userId) {
        ProfileResponse body = Downstream.call(SERVICE, () -> {
            try {
                return http.get().uri("/internal/profiles/{userId}", userId).retrieve().body(ProfileResponse.class);
            } catch (HttpClientErrorException.NotFound e) {
                // An answer, not a failure: the user has no profile (yet, or any more).
                return null;
            }
        });
        if (body == null) {
            return Optional.empty();
        }
        Header header = body.header() == null ? new Header(null, null) : body.header();
        Preferences preferences = body.preferences() == null ? new Preferences(null, null) : body.preferences();
        return Optional.of(new ProfileFacts(header.fullName(), header.email(), preferences.dailyApplicationCap(),
                preferences.timezone()));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProfileResponse(UUID userId, Header header, Preferences preferences) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Header(String fullName, String email) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Preferences(Integer dailyApplicationCap, String timezone) {}
}
