package com.jobradar.tailoring.domain.profile;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Everything tailoring reads about a user, as profile-service returned it. */
public record Profile(UUID userId, CvHeader header, List<ProfileBullet> bullets, List<BaseCv> baseCvs,
        List<Track> tracks) {

    public Profile {
        Objects.requireNonNull(userId, "userId");
        header = header == null ? CvHeader.empty() : header;
        bullets = bullets == null ? List.of() : List.copyOf(bullets);
        baseCvs = baseCvs == null ? List.of() : List.copyOf(baseCvs);
        tracks = tracks == null ? List.of() : List.copyOf(tracks);
    }

    /** The bullets that may appear on a CV, in profile order. */
    public List<ProfileBullet> selectableBullets() {
        return bullets.stream().filter(ProfileBullet::selectable).toList();
    }

    public Optional<ProfileBullet> bullet(UUID id) {
        return bullets.stream().filter(b -> b.id().equals(id)).findFirst();
    }

    public Optional<BaseCv> baseCv(UUID id) {
        return id == null ? Optional.empty() : baseCvs.stream().filter(b -> b.id().equals(id)).findFirst();
    }
}
