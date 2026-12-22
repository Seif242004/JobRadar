package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.CLOCK;
import static com.jobradar.profile.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.imports.ProfileSeed;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.ImportLedger;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import com.jobradar.starter.web.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class SeedImportServiceTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID userId = UUID.randomUUID();
    private final ImportLedger ledger = mock(ImportLedger.class);
    private final CvHeaderRepository headers = mock(CvHeaderRepository.class);
    private final PreferencesRepository preferencesRepository = mock(PreferencesRepository.class);
    private final BulletRepository bullets = mock(BulletRepository.class);
    private final ProfileProvisioningService provisioning = mock(ProfileProvisioningService.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private final CvHeader header = CvHeader.create(userId, HeaderValues.empty(), NOW);
    private final Preferences preferences = Preferences.create(userId, PreferenceValues.defaults(), NOW);
    private SeedImportService service;
    private ProfileSeed seed;

    @BeforeEach
    void setUp() throws IOException {
        Fixtures.saveReturnsArgument(bullets);
        when(headers.findById(userId)).thenReturn(Optional.of(header));
        when(preferencesRepository.findById(userId)).thenReturn(Optional.of(preferences));
        when(ledger.recordIfNew(eq(userId), eq("seed"), anyString(), eq(NOW))).thenReturn(true);
        BulletService bulletService = Fixtures.bulletService(bullets, mock(BaseCvRepository.class), provisioning,
                changes);
        service = new SeedImportService(ledger, headers, preferencesRepository, bullets, bulletService, provisioning,
                changes, json, CLOCK);
        try (InputStream in = getClass().getResourceAsStream("/seed/profile.example.json")) {
            seed = json.readValue(in, ProfileSeed.class);
        }
    }

    @Test
    void firstImportFillsTheWholeProfileAndAnnouncesItOnce() {
        SeedImportService.Result result = service.importSeed(userId, seed);

        assertThat(result.applied()).isTrue();
        assertThat(result.bulletsCreated()).isEqualTo(2);
        assertThat(result.headerUpdated()).isTrue();
        assertThat(result.preferencesUpdated()).isTrue();
        assertThat(header.values().fullName()).isEqualTo("Your Name");
        assertThat(preferences.values().roles()).containsExactly("Backend Engineer");

        ArgumentCaptor<Bullet> saved = ArgumentCaptor.forClass(Bullet.class);
        verify(bullets, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).allSatisfy(b -> {
            assertThat(b.status()).isEqualTo(BulletStatus.ACTIVE);
            assertThat(b.source()).isEqualTo(BulletSource.SEED_IMPORT);
        });
        assertThat(recordedSections()).containsExactlyInAnyOrder(
                ProfileSection.HEADER, ProfileSection.PREFERENCES, ProfileSection.BULLETS);
    }

    @Test
    void theSameContentTwiceIsANoOp() {
        when(ledger.recordIfNew(eq(userId), eq("seed"), anyString(), any())).thenReturn(false);

        SeedImportService.Result result = service.importSeed(userId, seed);

        assertThat(result.applied()).isFalse();
        verify(bullets, never()).save(any());
        verifyNoInteractions(changes);
        assertThat(header.values().fullName()).isNull();
    }

    @Test
    void bulletsTheUserAlreadyHasAreSkipped() {
        when(bullets.existsByUserIdAndSectionAndText(userId, BulletSection.EXPERIENCE,
                "Built 15+ REST services with Spring Boot and PostgreSQL.")).thenReturn(true);

        SeedImportService.Result result = service.importSeed(userId, seed);

        assertThat(result.bulletsCreated()).isEqualTo(1);
        assertThat(result.bulletsSkipped()).isEqualTo(1);
    }

    @Test
    void preferencesOfAnOnboardedUserWinOverTheFile() {
        preferences.completeOnboarding(NOW);

        SeedImportService.Result result = service.importSeed(userId, seed);

        assertThat(result.preferencesUpdated()).isFalse();
        assertThat(preferences.values()).isEqualTo(PreferenceValues.defaults());
        assertThat(recordedSections()).doesNotContain(ProfileSection.PREFERENCES);
    }

    @Test
    void bulletsToVerifyArriveAsDraftsAndAreNotAnnounced() {
        ProfileSeed onlyDrafts = new ProfileSeed(null, null, null, null, List.of(new ProfileSeed.Entry("project",
                "JobRadar", null, null, List.of(), List.of(new ProfileSeed.Bullet("Shipped the MVP.", true)))));

        SeedImportService.Result result = service.importSeed(userId, onlyDrafts);

        assertThat(result.draftsCreated()).isEqualTo(1);
        assertThat(result.bulletsCreated()).isZero();
        assertThat(recordedSections()).doesNotContain(ProfileSection.BULLETS);
    }

    @Test
    void theHashIgnoresFormattingButNotContent() {
        // The example file is pretty-printed; the same content sent compact must hash the same.
        ProfileSeed reformatted = json.readValue(json.writeValueAsString(seed), ProfileSeed.class);
        ProfileSeed changed = new ProfileSeed("other@example.com", seed.dailyApplyCap(), seed.preferences(), seed.cv(),
                seed.entries());
        assertThat(service.contentHash(reformatted)).isEqualTo(service.contentHash(seed)).hasSize(64);
        assertThat(service.contentHash(changed)).isNotEqualTo(service.contentHash(seed));
    }

    @SuppressWarnings("unchecked")
    private Collection<ProfileSection> recordedSections() {
        ArgumentCaptor<Collection<ProfileSection>> sections = ArgumentCaptor.forClass(Collection.class);
        verify(changes).record(eq(userId), sections.capture());
        return sections.getValue();
    }

    @Test
    void refusesAnOversizedFileBeforeWritingAnything() {
        List<ProfileSeed.Bullet> many = java.util.stream.IntStream.range(0, SeedImportService.MAX_BULLETS + 1)
                .mapToObj(i -> new ProfileSeed.Bullet("Bullet " + i, false)).toList();
        ProfileSeed huge = new ProfileSeed(null, null, null, null,
                List.of(new ProfileSeed.Entry("project", "Big", null, null, List.of(), many)));

        assertThatThrownBy(() -> SeedImportService.checkSize(huge))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.type().toString()).endsWith("/seed-too-large"));
    }

    @Test
    void aNormalFilePassesTheSizeCheck() {
        ProfileSeed small = new ProfileSeed(null, null, null, null, List.of(new ProfileSeed.Entry("project",
                "JobRadar", null, null, List.of("Java"), List.of(new ProfileSeed.Bullet("Shipped the MVP.", false)))));
        SeedImportService.checkSize(small);
    }
}
