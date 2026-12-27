package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.NOW;
import static com.jobradar.profile.application.Fixtures.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.domain.BaseCv;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class BulletServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final BulletRepository bullets = mock(BulletRepository.class);
    private final BaseCvRepository baseCvs = mock(BaseCvRepository.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private BulletService service;

    @BeforeEach
    void setUp() {
        Fixtures.saveReturnsArgument(bullets);
        service = Fixtures.bulletService(bullets, baseCvs, mock(ProfileProvisioningService.class), changes);
    }

    @Test
    void aTypedBulletIsActiveEnrichedAndAnnounced() {
        when(bullets.nextPosition(userId, BulletSection.EXPERIENCE)).thenReturn(4);

        BulletView view = service.create(userId, BulletInput.of(BulletSection.EXPERIENCE, "Acme",
                "Cut p95 latency by 40% with Redis caching in a Spring Boot service."));

        assertThat(view.status()).isEqualTo(BulletStatus.ACTIVE);
        assertThat(view.source()).isEqualTo(BulletSource.MANUAL);
        assertThat(view.position()).isEqualTo(4);
        assertThat(view.skills()).containsExactly("Redis", "Spring Boot");
        assertThat(view.tags()).containsExactly("redis", "spring-boot");
        assertThat(view.metrics()).containsExactly("40%");
        verify(changes).record(userId, ProfileSection.BULLETS);
    }

    @Test
    void theLinesOfACvAreAddedTogetherAndAnnouncedOnce() {
        Bullet known = stored(BulletStatus.ACTIVE);
        Bullet archived = Fixtures.bullet(userId, BulletSection.PROJECT, "An old line.", BulletStatus.ACTIVE);
        archived.archive(NOW);
        when(bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)).thenReturn(List.of(known, archived));
        when(bullets.nextPosition(userId, BulletSection.EXPERIENCE)).thenReturn(7);

        List<BulletView> added = service.createAll(userId, List.of(
                BulletInput.of(known.section(), null, known.text()),
                BulletInput.of(BulletSection.EXPERIENCE, "Acme", "Built an API."),
                BulletInput.of(BulletSection.EXPERIENCE, "Acme", "Wrote its tests."),
                BulletInput.of(BulletSection.EXPERIENCE, "Acme", "Wrote its tests."),
                BulletInput.of(BulletSection.PROJECT, null, "An old line.")));

        assertThat(added).extracting(BulletView::text)
                .containsExactly("Built an API.", "Wrote its tests.", "An old line.");
        assertThat(added).extracting(BulletView::position).startsWith(7, 8);
        assertThat(added).extracting(BulletView::status).containsOnly(BulletStatus.ACTIVE);
        verify(changes).record(userId, ProfileSection.BULLETS);
    }

    @Test
    void linesTheUserAlreadyHasAreNotAnnounced() {
        Bullet known = stored(BulletStatus.ACTIVE);
        when(bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)).thenReturn(List.of(known));

        assertThat(service.createAll(userId, List.of(BulletInput.of(known.section(), null, known.text())))).isEmpty();
        verifyNoInteractions(changes);
    }

    @Test
    void editingADraftIsNotAnnounced() {
        Bullet draft = stored(BulletStatus.DRAFT);
        service.update(userId, draft.id(), BulletInput.of(BulletSection.EXPERIENCE, null, "Reworded."));
        assertThat(draft.text()).isEqualTo("Reworded.");
        verifyNoInteractions(changes);
    }

    @Test
    void anArchivedBulletCannotBeEdited() {
        Bullet archived = stored(BulletStatus.ACTIVE);
        archived.archive(NOW);
        assertProblem(() -> service.update(userId, archived.id(),
                BulletInput.of(BulletSection.EXPERIENCE, null, "x")), HttpStatus.CONFLICT, "bullet-archived");
    }

    @Test
    void deletingTakesTheBulletOutOfBaseCvs() {
        Bullet bullet = stored(BulletStatus.ACTIVE);
        UUID other = UUID.randomUUID();
        BaseCv cv = BaseCv.create(UUID.randomUUID(), userId, "Backend", List.of(other, bullet.id()), NOW);
        when(baseCvs.findByUserIdOrderByCreatedAtAsc(userId)).thenReturn(List.of(cv));

        service.delete(userId, bullet.id());

        verify(bullets).delete(bullet);
        assertThat(cv.bulletIds()).containsExactly(other);
        assertThat(recordedSections()).containsExactlyInAnyOrder(ProfileSection.BULLETS, ProfileSection.BASE_CVS);
    }

    @Test
    void confirmingActivatesOnlyDrafts() {
        Bullet draft = stored(BulletStatus.DRAFT);
        Bullet active = stored(BulletStatus.ACTIVE);
        when(bullets.findByUserIdAndIdIn(eq(userId), anyCollection())).thenReturn(List.of(draft, active));

        List<BulletView> confirmed = service.confirmDrafts(userId, List.of(draft.id(), active.id()));

        assertThat(confirmed).extracting(BulletView::id).containsExactly(draft.id());
        assertThat(draft.status()).isEqualTo(BulletStatus.ACTIVE);
        verify(changes).record(userId, ProfileSection.BULLETS);
    }

    @Test
    void anUnknownIdIsNotFound() {
        when(bullets.findByUserIdAndIdIn(eq(userId), anyCollection())).thenReturn(List.of());
        assertProblem(() -> service.confirmDrafts(userId, List.of(UUID.randomUUID())), HttpStatus.NOT_FOUND,
                "not-found");
    }

    @Test
    void draftsSkipDuplicatesAndStayQuiet() {
        when(bullets.existsByUserIdAndSectionAndText(userId, BulletSection.SKILL, "Languages: Java")).thenReturn(true);

        List<BulletView> created = service.addAgentDrafts(userId, List.of(
                BulletInput.of(BulletSection.SKILL, null, "Languages: Java"),
                BulletInput.of(BulletSection.PROJECT, "JobRadar", "Built it with Kafka."),
                BulletInput.of(BulletSection.PROJECT, "JobRadar", "Built it with Kafka.")));

        assertThat(created).singleElement().satisfies(b -> {
            assertThat(b.status()).isEqualTo(BulletStatus.DRAFT);
            assertThat(b.source()).isEqualTo(BulletSource.AGENT);
            assertThat(b.skills()).containsExactly("Kafka");
        });
        verifyNoInteractions(changes);
    }

    @Test
    void oneCallCannotFloodTheProfileWithDrafts() {
        List<BulletInput> many = Collections.nCopies(ProfileSettings.defaults().maxDraftsPerImport() + 1,
                BulletInput.of(BulletSection.OTHER, null, "x"));
        assertProblem(() -> service.addAgentDrafts(userId, many), HttpStatus.BAD_REQUEST, "too-many-drafts");
        verify(bullets, never()).save(any());
    }

    @Test
    void discardingDraftsKeepsActiveBulletsAndIsQuiet() {
        Bullet draft = stored(BulletStatus.DRAFT);
        when(bullets.findByUserIdAndStatusOrderBySectionAscPositionAscCreatedAtAsc(userId, BulletStatus.DRAFT))
                .thenReturn(List.of(draft));

        assertThat(service.discardDrafts(userId, List.of())).isEqualTo(1);

        verify(bullets).delete(draft);
        verifyNoInteractions(changes);
    }

    private Bullet stored(BulletStatus status) {
        Bullet bullet = Fixtures.bullet(userId, BulletSection.EXPERIENCE, "Did " + UUID.randomUUID(), status);
        when(bullets.findByIdAndUserId(bullet.id(), userId)).thenReturn(Optional.of(bullet));
        return bullet;
    }

    @SuppressWarnings("unchecked")
    private Collection<ProfileSection> recordedSections() {
        ArgumentCaptor<Collection<ProfileSection>> sections = ArgumentCaptor.forClass(Collection.class);
        verify(changes).record(eq(userId), sections.capture());
        return sections.getValue();
    }
}
