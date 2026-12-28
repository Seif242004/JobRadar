package com.jobradar.matching.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.matching.application.port.ProfileDirectory;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.Track;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** {@code GET /internal/profiles/{userId}} on profile-service (docs/v2/16-internal-apis.md). */
public class ProfileServiceClient implements ProfileDirectory {

    static final String SERVICE = "profile-service";

    private static final List<String> ALL_POLICIES = List.of("REMOTE", "HYBRID", "ONSITE");

    private final RestClient http;

    public ProfileServiceClient(RestClient http) {
        this.http = http;
    }

    @Override
    public Optional<Profile> find(UUID userId) {
        ProfileResponse body = Downstream.call(SERVICE, () -> {
            try {
                return http.get().uri("/internal/profiles/{userId}", userId).retrieve().body(ProfileResponse.class);
            } catch (HttpClientErrorException.NotFound e) {
                // 404 is an answer, not a failure: the user has no profile (any more).
                return null;
            }
        });
        if (body == null || body.userId() == null) {
            return Optional.empty();
        }
        return Optional.of(body.toProfile());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProfileResponse(UUID userId, PreferencesDto preferences, List<BulletDto> bullets, List<TrackDto> tracks,
            List<WatchDto> watchlist) {

        Profile toProfile() {
            return new Profile(userId,
                    preferences == null ? MatchingPreferences.any() : preferences.toDomain(),
                    orEmpty(bullets).stream().map(b -> new Bullet(b.id(), b.text(), b.tags())).toList(),
                    orEmpty(tracks).stream().filter(TrackDto::isActive)
                            .map(t -> new Track(t.id(), t.name(), t.roles(), t.keywords())).toList(),
                    orEmpty(watchlist).stream().map(WatchDto::companyName).filter(n -> n != null && !n.isBlank()).toList());
        }
    }

    /**
     * {@code remote} is a list of accepted policies in the contract; an older boolean form ("remote ok")
     * is accepted too, so a profile-service mid-migration cannot break matching.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PreferencesDto(List<String> roles, List<String> levels, List<String> cities, JsonNode remote,
            List<String> jobTypes, Integer maxPostingAgeDays, List<String> excludeKeywords, List<String> titleKeywords,
            Integer maxYearsExperience, String timezone, List<String> fields, Boolean aiConsent) {

        MatchingPreferences toDomain() {
            return new MatchingPreferences(roles, levels, cities, remotePolicies(), jobTypes,
                    maxPostingAgeDays == null ? 0 : maxPostingAgeDays, excludeKeywords, titleKeywords,
                    maxYearsExperience == null ? 0 : maxYearsExperience, timezone, fields, aiConsent);
        }

        private List<String> remotePolicies() {
            if (remote == null || remote.isNull() || remote.isMissingNode()) {
                return List.of();
            }
            if (remote.isBoolean()) {
                return remote.booleanValue() ? ALL_POLICIES : List.of("HYBRID", "ONSITE");
            }
            if (remote.isArray()) {
                return remote.valueStream().map(JsonNode::asString).toList();
            }
            return List.of();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BulletDto(UUID id, String text, List<String> tags) {}

    /** A paused track ({@code active: false}) is still listed by profile-service but must not be matched. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TrackDto(UUID id, String name, List<String> roles, List<String> keywords, Boolean active) {

        boolean isActive() {
            return active == null || active;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WatchDto(String companyName) {}

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
