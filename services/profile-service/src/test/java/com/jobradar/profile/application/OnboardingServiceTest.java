package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.CLOCK;
import static com.jobradar.profile.application.Fixtures.NOW;
import static com.jobradar.profile.application.Fixtures.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OnboardingServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final CvHeaderRepository headers = mock(CvHeaderRepository.class);
    private final PreferencesRepository preferencesRepository = mock(PreferencesRepository.class);
    private final BulletRepository bullets = mock(BulletRepository.class);
    private final TrackRepository tracks = mock(TrackRepository.class);
    private final BaseCvRepository baseCvs = mock(BaseCvRepository.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private final OnboardingService service = new OnboardingService(headers, preferencesRepository, bullets, tracks,
            baseCvs, changes, ProfileSettings.defaults(), CLOCK);
    private Preferences preferences;

    @BeforeEach
    void setUp() {
        HeaderValues named = new HeaderValues("Jane Doe", null, "jane@example.com", null, null, List.of(), List.of(),
                List.of(), List.of());
        when(headers.findById(userId)).thenReturn(Optional.of(CvHeader.create(userId, named, NOW)));
        PreferenceValues d = PreferenceValues.defaults();
        preferences = Preferences.create(userId, new PreferenceValues(List.of("Backend Engineer"), d.levels(),
                d.cities(), d.remote(), d.jobTypes(), d.maxPostingAgeDays(), d.excludeKeywords(), d.timezone(),
                d.dailyApplicationCap(), d.fields(), false), NOW);
        when(preferencesRepository.findById(userId)).thenReturn(Optional.of(preferences));
        when(tracks.countByUserId(userId)).thenReturn(1L);
    }

    @Test
    void cannotCompleteWithOpenSteps() {
        when(bullets.countByUserIdAndStatus(userId, BulletStatus.ACTIVE)).thenReturn(4L);

        assertThat(service.status(userId).ready()).isFalse();
        assertProblem(() -> service.complete(userId), HttpStatus.CONFLICT, "onboarding-incomplete");
        assertThat(preferences.onboardingCompletedAt()).isNull();
        verifyNoInteractions(changes);
    }

    @Test
    void completesOnceEveryStepIsDoneAndOnlyAnnouncesTheFirstTime() {
        when(bullets.countByUserIdAndStatus(userId, BulletStatus.ACTIVE)).thenReturn(5L);

        assertThat(service.complete(userId).completed()).isTrue();
        service.complete(userId);

        assertThat(preferences.onboardingCompletedAt()).isEqualTo(NOW);
        verify(changes, times(1)).record(userId, ProfileSection.PREFERENCES);
    }
}
