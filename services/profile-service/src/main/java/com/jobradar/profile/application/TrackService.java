package com.jobradar.profile.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.view.TrackView;
import com.jobradar.profile.domain.Track;
import com.jobradar.profile.domain.TrackValues;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Job tracks let a user search for several kinds of role at once, each with its own keywords and base
 * CV. They steer matching, so a change is announced as {@code PREFERENCES}.
 */
@Service
public class TrackService {

    private final TrackRepository tracks;
    private final BaseCvRepository baseCvs;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public TrackService(TrackRepository tracks, BaseCvRepository baseCvs, ProfileProvisioningService provisioning,
            ProfileChanges changes, Clock clock) {
        this.tracks = tracks;
        this.baseCvs = baseCvs;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TrackView> list(UUID userId) {
        return tracks.findByUserIdOrderByCreatedAtAsc(userId).stream().map(TrackView::of).toList();
    }

    @Transactional(readOnly = true)
    public TrackView get(UUID userId, UUID id) {
        return TrackView.of(owned(userId, id));
    }

    @Transactional
    public TrackView create(UUID userId, TrackValues values) {
        provisioning.ensureProfile(userId);
        requireUniqueName(userId, values.name());
        requireOwnBaseCv(userId, values.baseCvId());
        Track track = tracks.save(Track.create(UuidV7.next(clock), userId, values, clock.instant()));
        changes.record(userId, ProfileSection.PREFERENCES);
        return TrackView.of(track);
    }

    @Transactional
    public TrackView update(UUID userId, UUID id, TrackValues values) {
        Track track = owned(userId, id);
        if (!track.values().name().equalsIgnoreCase(values.name())) {
            requireUniqueName(userId, values.name());
        }
        requireOwnBaseCv(userId, values.baseCvId());
        track.update(values, clock.instant());
        changes.record(userId, ProfileSection.PREFERENCES);
        return TrackView.of(track);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        tracks.delete(owned(userId, id));
        changes.record(userId, ProfileSection.PREFERENCES);
    }

    private Track owned(UUID userId, UUID id) {
        return tracks.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Track", id));
    }

    private void requireUniqueName(UUID userId, String name) {
        if (tracks.existsByUserIdAndNameIgnoreCase(userId, name)) {
            throw ApiException.conflict("track-name-taken", "Track name taken",
                    "you already have a track named \"" + name + "\"");
        }
    }

    private void requireOwnBaseCv(UUID userId, UUID baseCvId) {
        if (baseCvId != null && baseCvs.findByIdAndUserId(baseCvId, userId).isEmpty()) {
            throw ApiException.badRequest("invalid-base-cv", "Invalid base CV",
                    "base CV " + baseCvId + " does not exist or is not yours");
        }
    }
}
