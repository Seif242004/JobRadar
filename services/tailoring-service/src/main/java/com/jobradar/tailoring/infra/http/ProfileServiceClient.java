package com.jobradar.tailoring.infra.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.jobradar.tailoring.application.port.ProfileDirectory;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.BulletStatus;
import com.jobradar.tailoring.domain.profile.CvHeader;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.profile.Track;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
    record ProfileResponse(UUID userId, HeaderDto header, List<BulletDto> bullets, List<BaseCvDto> baseCvs,
            List<TrackDto> tracks, PreferencesDto preferences) {

        Profile toProfile() {
            List<ProfileBullet> mapped = new ArrayList<>();
            List<BulletDto> list = orEmpty(bullets);
            for (int i = 0; i < list.size(); i++) {
                BulletDto b = list.get(i);
                if (b != null && b.id() != null) {
                    mapped.add(b.toDomain(i));
                }
            }
            return new Profile(userId, header == null ? CvHeader.empty() : header.toDomain(), mapped,
                    orEmpty(baseCvs).stream().filter(c -> c.id() != null)
                            .map(c -> new BaseCv(c.id(), c.name(), c.trackId(), c.bulletIds())).toList(),
                    orEmpty(tracks).stream().filter(t -> t.id() != null)
                            .map(t -> new Track(t.id(), t.name(), t.roles(), t.keywords(), t.baseCvId(),
                                    t.active() == null || t.active()))
                            .toList(), preferences != null && Boolean.TRUE.equals(preferences.aiConsent()));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PreferencesDto(Boolean aiConsent) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record HeaderDto(String fullName, String headline, String email, String phone, String location,
            List<CvHeader.Link> links, List<CvHeader.Education> education, List<String> languages,
            List<CvHeader.GroupDetail> groups) {

        CvHeader toDomain() {
            return new CvHeader(fullName, headline, email, phone, location, links, education, languages, groups);
        }
    }

    /**
     * A missing status reads as DRAFT ({@link BulletStatus#parse}), so a payload that forgot it can never
     * put an unconfirmed bullet on a CV; a missing position falls back to the list order.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record BulletDto(UUID id, String section, String group, String text, List<String> tags, List<String> skills,
            Integer priority, Integer position, String status, Instant updatedAt) {

        ProfileBullet toDomain(int index) {
            return new ProfileBullet(id, BulletSection.fromLabel(section), group, text, tags, skills,
                    priority == null ? 3 : Math.max(1, Math.min(5, priority)), position == null ? index : position,
                    BulletStatus.parse(status), updatedAt);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BaseCvDto(UUID id, String name, UUID trackId, List<UUID> bulletIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TrackDto(UUID id, String name, List<String> roles, List<String> keywords, UUID baseCvId, Boolean active) {}

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
