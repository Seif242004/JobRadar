package com.jobradar.profile.application;

import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.port.ProfileRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.port.WatchlistRepository;
import com.jobradar.profile.application.view.BaseCvView;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.application.view.PreferencesView;
import com.jobradar.profile.application.view.ProfileView;
import com.jobradar.profile.application.view.TrackView;
import com.jobradar.profile.application.view.WatchlistView;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import com.jobradar.profile.domain.Profile;
import com.jobradar.profile.domain.Track;
import com.jobradar.starter.web.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Assembles the full profile in the shape of docs/v2/16-internal-apis.md. */
@Service
public class ProfileQueryService {

    private final ProfileRepository profiles;
    private final CvHeaderRepository headers;
    private final PreferencesRepository preferences;
    private final BulletRepository bullets;
    private final BaseCvRepository baseCvs;
    private final TrackRepository tracks;
    private final WatchlistRepository watchlist;

    public ProfileQueryService(ProfileRepository profiles, CvHeaderRepository headers,
            PreferencesRepository preferences, BulletRepository bullets, BaseCvRepository baseCvs,
            TrackRepository tracks, WatchlistRepository watchlist) {
        this.profiles = profiles;
        this.headers = headers;
        this.preferences = preferences;
        this.bullets = bullets;
        this.baseCvs = baseCvs;
        this.tracks = tracks;
        this.watchlist = watchlist;
    }

    /**
     * The owner's view: every bullet with its status (drafts and archived included, so the editor can
     * show them). A user without a profile yet sees an empty one; nothing is written by a read.
     */
    @Transactional(readOnly = true)
    public ProfileView forOwner(UUID userId) {
        return assemble(userId, profiles.findById(userId), false);
    }

    /**
     * What other services see: only active bullets, and base CVs reference only those, so a consumer
     * never meets a bullet ID it cannot resolve.
     */
    @Transactional(readOnly = true)
    public ProfileView forService(UUID userId) {
        Optional<Profile> profile = profiles.findById(userId);
        if (profile.isEmpty()) {
            throw ApiException.notFound("Profile", userId);
        }
        return assemble(userId, profile, true);
    }

    private ProfileView assemble(UUID userId, Optional<Profile> profile, boolean activeOnly) {
        HeaderView header = HeaderView.of(headers.findById(userId).map(CvHeader::values).orElse(HeaderValues.empty()));
        Optional<Preferences> prefs = preferences.findById(userId);
        PreferencesView preferencesView = PreferencesView.of(
                prefs.map(Preferences::values).orElse(PreferenceValues.defaults()),
                prefs.map(Preferences::onboardingCompletedAt).orElse(null));

        List<Bullet> bulletRows = activeOnly
                ? bullets.findByUserIdAndStatusOrderBySectionAscPositionAscCreatedAtAsc(userId, BulletStatus.ACTIVE)
                : bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId);
        Set<UUID> visibleIds = bulletRows.stream().map(Bullet::id).collect(Collectors.toSet());

        List<Track> trackRows = tracks.findByUserIdOrderByCreatedAtAsc(userId);
        Map<UUID, UUID> trackByBaseCv = trackRows.stream()
                .filter(t -> t.baseCvId() != null)
                .collect(Collectors.toMap(Track::baseCvId, Track::id, (first, second) -> first));
        List<BaseCvView> baseCvViews = baseCvs.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(cv -> BaseCvService.view(cv, trackByBaseCv))
                .map(v -> new BaseCvView(v.id(), v.name(), v.trackId(),
                        v.bulletIds().stream().filter(visibleIds::contains).toList()))
                .toList();

        return new ProfileView(
                userId,
                header,
                preferencesView,
                bulletRows.stream().map(BulletView::of).toList(),
                baseCvViews,
                trackRows.stream().map(TrackView::of).toList(),
                watchlist.findByUserIdOrderByCompanyNameAsc(userId).stream().map(WatchlistView::of).toList(),
                profile.map(Profile::updatedAt).orElse(null));
    }
}
