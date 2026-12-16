package com.jobradar.profile.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.view.BaseCvView;
import com.jobradar.profile.domain.BaseCv;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.Track;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Base CV use cases: named, ordered selections of active bullets. */
@Service
public class BaseCvService {

    private final BaseCvRepository baseCvs;
    private final BulletRepository bullets;
    private final TrackRepository tracks;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public BaseCvService(BaseCvRepository baseCvs, BulletRepository bullets, TrackRepository tracks,
            ProfileProvisioningService provisioning, ProfileChanges changes, Clock clock) {
        this.baseCvs = baseCvs;
        this.bullets = bullets;
        this.tracks = tracks;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<BaseCvView> list(UUID userId) {
        Map<UUID, UUID> trackByBaseCv = trackIndex(userId);
        return baseCvs.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(cv -> view(cv, trackByBaseCv))
                .toList();
    }

    @Transactional(readOnly = true)
    public BaseCvView get(UUID userId, UUID id) {
        return view(owned(userId, id), trackIndex(userId));
    }

    @Transactional
    public BaseCvView create(UUID userId, String name, List<UUID> bulletIds) {
        provisioning.ensureProfile(userId);
        requireUniqueName(userId, name);
        List<UUID> ids = bulletIds == null ? List.of() : bulletIds;
        requireActiveBullets(userId, ids);
        BaseCv cv = baseCvs.save(BaseCv.create(UuidV7.next(clock), userId, name, ids, clock.instant()));
        changes.record(userId, ProfileSection.BASE_CVS);
        return view(cv, trackIndex(userId));
    }

    @Transactional
    public BaseCvView rename(UUID userId, UUID id, String name) {
        BaseCv cv = owned(userId, id);
        if (!cv.name().equalsIgnoreCase(name.strip())) {
            requireUniqueName(userId, name);
        }
        cv.rename(name, clock.instant());
        changes.record(userId, ProfileSection.BASE_CVS);
        return view(cv, trackIndex(userId));
    }

    /** Replaces the selection and its order. */
    @Transactional
    public BaseCvView setBullets(UUID userId, UUID id, List<UUID> bulletIds) {
        BaseCv cv = owned(userId, id);
        requireActiveBullets(userId, bulletIds);
        cv.setBullets(bulletIds, clock.instant());
        changes.record(userId, ProfileSection.BASE_CVS);
        return view(cv, trackIndex(userId));
    }

    /** Deletes the base CV; tracks that used it keep existing without one. */
    @Transactional
    public void delete(UUID userId, UUID id) {
        BaseCv cv = owned(userId, id);
        Set<ProfileSection> sections = EnumSet.of(ProfileSection.BASE_CVS);
        for (Track track : tracks.findByUserIdAndBaseCvId(userId, id)) {
            track.detachBaseCv(clock.instant());
            sections.add(ProfileSection.PREFERENCES);
        }
        baseCvs.delete(cv);
        changes.record(userId, sections);
    }

    BaseCv owned(UUID userId, UUID id) {
        return baseCvs.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Base CV", id));
    }

    private void requireUniqueName(UUID userId, String name) {
        if (name != null && baseCvs.existsByUserIdAndNameIgnoreCase(userId, name.strip())) {
            throw ApiException.conflict("base-cv-name-taken", "Base CV name taken",
                    "you already have a base CV named \"" + name.strip() + "\"");
        }
    }

    /** A base CV may only contain the user's own active bullets: drafts are unreviewed, archived ones retired. */
    private void requireActiveBullets(UUID userId, List<UUID> bulletIds) {
        Set<UUID> wanted = new LinkedHashSet<>(bulletIds);
        if (wanted.isEmpty()) {
            return;
        }
        Map<UUID, Bullet> found = bullets.findByUserIdAndIdIn(userId, wanted).stream()
                .collect(Collectors.toMap(Bullet::id, Function.identity()));
        List<UUID> invalid = wanted.stream().filter(id -> !found.containsKey(id) || !found.get(id).isActive()).toList();
        if (!invalid.isEmpty()) {
            throw ApiException.badRequest("invalid-bullets", "Invalid bullets",
                    "these bullets are not your active bullets: " + invalid);
        }
    }

    private Map<UUID, UUID> trackIndex(UUID userId) {
        return tracks.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .filter(t -> t.baseCvId() != null)
                .collect(Collectors.toMap(Track::baseCvId, Track::id, (first, second) -> first));
    }

    static BaseCvView view(BaseCv cv, Map<UUID, UUID> trackByBaseCv) {
        return new BaseCvView(cv.id(), cv.name(), trackByBaseCv.get(cv.id()), cv.bulletIds());
    }
}
