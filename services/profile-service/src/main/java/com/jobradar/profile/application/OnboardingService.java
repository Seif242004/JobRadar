package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.view.OnboardingView;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.OnboardingStatus;
import com.jobradar.profile.domain.Preferences;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The onboarding checklist and its completion. */
@Service
public class OnboardingService {

    private final CvHeaderRepository headers;
    private final PreferencesRepository preferences;
    private final BulletRepository bullets;
    private final TrackRepository tracks;
    private final BaseCvRepository baseCvs;
    private final ProfileChanges changes;
    private final ProfileSettings settings;
    private final Clock clock;

    public OnboardingService(CvHeaderRepository headers, PreferencesRepository preferences, BulletRepository bullets,
            TrackRepository tracks, BaseCvRepository baseCvs, ProfileChanges changes, ProfileSettings settings,
            Clock clock) {
        this.headers = headers;
        this.preferences = preferences;
        this.bullets = bullets;
        this.tracks = tracks;
        this.baseCvs = baseCvs;
        this.changes = changes;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OnboardingView status(UUID userId) {
        return OnboardingView.of(evaluate(userId));
    }

    /** Marks onboarding complete once every step is done; completing twice is harmless. */
    @Transactional
    public OnboardingView complete(UUID userId) {
        OnboardingStatus status = evaluate(userId);
        if (!status.ready()) {
            throw ApiException.conflict("onboarding-incomplete", "Onboarding is not finished",
                    "these steps are still open: " + String.join(", ", status.missingSteps()));
        }
        Preferences prefs = preferences.findById(userId).orElseThrow();
        if (prefs.onboardingCompletedAt() == null) {
            prefs.completeOnboarding(clock.instant());
            changes.record(userId, ProfileSection.PREFERENCES);
        }
        return OnboardingView.of(evaluate(userId));
    }

    private OnboardingStatus evaluate(UUID userId) {
        Optional<Preferences> prefs = preferences.findById(userId);
        OnboardingStatus.Facts facts = new OnboardingStatus.Facts(
                headers.findById(userId).map(CvHeader::isComplete).orElse(false),
                prefs.map(Preferences::hasSearchCriteria).orElse(false),
                bullets.countByUserIdAndStatus(userId, BulletStatus.ACTIVE),
                tracks.countByUserId(userId),
                baseCvs.countByUserId(userId),
                prefs.map(Preferences::onboardingCompletedAt).orElse(null));
        return OnboardingStatus.evaluate(facts, settings.onboardingRequiredBullets());
    }
}
