package com.jobradar.profile.application;

import static com.jobradar.profile.application.Fixtures.CLOCK;
import static com.jobradar.profile.application.Fixtures.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.port.SuggestionRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.view.SuggestionView;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.BulletSuggestion;
import com.jobradar.profile.domain.SuggestionAuthor;
import com.jobradar.profile.domain.SuggestionFlag;
import com.jobradar.profile.domain.SuggestionStatus;
import com.jobradar.profile.domain.ValidationOutcome;
import com.jobradar.profile.domain.validation.NoInventionValidator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class SuggestionServiceTest {

    private static final String ORIGINAL = "Built 15+ REST services with Spring Boot and PostgreSQL.";

    private final UUID userId = UUID.randomUUID();
    private final SuggestionRepository suggestions = mock(SuggestionRepository.class);
    private final BulletRepository bullets = mock(BulletRepository.class);
    private final CvHeaderRepository headers = mock(CvHeaderRepository.class);
    private final PreferencesRepository preferences = mock(PreferencesRepository.class);
    private final TrackRepository tracks = mock(TrackRepository.class);
    private final ProfileProvisioningService provisioning = mock(ProfileProvisioningService.class);
    private final ProfileChanges changes = mock(ProfileChanges.class);
    private SuggestionService service;
    private Bullet bullet;

    @BeforeEach
    void setUp() {
        Fixtures.saveReturnsArgument(bullets);
        when(suggestions.save(any(BulletSuggestion.class))).thenAnswer(inv -> inv.getArgument(0));
        BulletService bulletService = Fixtures.bulletService(bullets, mock(BaseCvRepository.class), provisioning,
                changes);
        service = new SuggestionService(suggestions, bullets, headers, preferences, tracks, bulletService,
                Fixtures.enricher(), new NoInventionValidator(Fixtures.DICTIONARY, 220), provisioning, changes, CLOCK);
        bullet = Fixtures.bullet(userId, BulletSection.EXPERIENCE, ORIGINAL, BulletStatus.ACTIVE);
        when(bullets.findByIdAndUserId(bullet.id(), userId)).thenReturn(Optional.of(bullet));
        when(bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)).thenReturn(List.of(bullet));
    }

    @Test
    void aFaithfulRewriteIsStoredPendingWithoutFlags() {
        SuggestionView view = propose("Designed and built 15+ RESTful services using Spring Boot and Postgres.");
        assertThat(view.status()).isEqualTo(SuggestionStatus.PENDING);
        assertThat(view.flags()).isEmpty();
        assertThat(view.originalText()).isEqualTo(ORIGINAL);
        assertThat(view.createdBy()).isEqualTo(SuggestionAuthor.AGENT);
    }

    @Test
    void inventedSkillsAndNumbersAreFlagged() {
        SuggestionView view = propose("Built 40 REST services with Spring Boot, PostgreSQL and Kubernetes.");
        assertThat(view.flags()).containsExactlyInAnyOrder(SuggestionFlag.NEW_SKILL, SuggestionFlag.NEW_NUMBER);
        assertThat(view.flagDetails()).anyMatch(d -> d.contains("Kubernetes")).anyMatch(d -> d.contains("40"));
    }

    @Test
    void aNewBulletNeedsASection() {
        assertProblem(() -> service.propose(userId,
                        List.of(new SuggestionInput(null, null, null, "Mentored two interns.", null)),
                        SuggestionAuthor.AGENT),
                HttpStatus.BAD_REQUEST, "section-required");
    }

    @Test
    void acceptingAFlaggedSuggestionNeedsAnAcknowledgement() {
        BulletSuggestion flagged = stored("Built 15+ REST services with Spring Boot, PostgreSQL and Kafka.");
        assertThat(flagged.isFlagged()).isTrue();

        assertProblem(() -> service.accept(userId, flagged.id(), false), HttpStatus.CONFLICT,
                "flags-not-acknowledged");
        assertThat(bullet.text()).isEqualTo(ORIGINAL);

        SuggestionService.Accepted accepted = service.accept(userId, flagged.id(), true);
        assertThat(accepted.suggestion().status()).isEqualTo(SuggestionStatus.ACCEPTED);
        assertThat(bullet.text()).isEqualTo("Built 15+ REST services with Spring Boot, PostgreSQL and Kafka.");
        verify(changes).record(userId, ProfileSection.BULLETS);
    }

    @Test
    void aSuggestionForAnEditedBulletIsStale() {
        BulletSuggestion clean = stored("Built 15+ RESTful services with Spring Boot and PostgreSQL.");
        bullet.edit(bullet.content().withText("Built 16 REST services.", List.of("16")), Fixtures.NOW);

        assertProblem(() -> service.accept(userId, clean.id(), false), HttpStatus.CONFLICT, "suggestion-stale");
        verifyNoInteractions(changes);
    }

    @Test
    void acceptingANewBulletCreatesAnActiveAgentBullet() {
        BulletSuggestion suggestion = BulletSuggestion.newBullet(UUID.randomUUID(), userId, BulletSection.PROJECT,
                "JobRadar", "Built a job-search copilot in Java.", "from chat", new ValidationOutcome(Set.of(), List.of()),
                SuggestionAuthor.AGENT, Fixtures.NOW);
        when(suggestions.findByIdAndUserId(suggestion.id(), userId)).thenReturn(Optional.of(suggestion));

        SuggestionService.Accepted accepted = service.accept(userId, suggestion.id(), false);

        ArgumentCaptor<Bullet> saved = ArgumentCaptor.forClass(Bullet.class);
        verify(bullets).save(saved.capture());
        assertThat(saved.getValue().status()).isEqualTo(BulletStatus.ACTIVE);
        assertThat(saved.getValue().source()).isEqualTo(BulletSource.AGENT);
        assertThat(saved.getValue().skills()).containsExactly("Java");
        assertThat(accepted.bullet().group()).isEqualTo("JobRadar");
        verify(changes).record(userId, ProfileSection.BULLETS);
    }

    @Test
    void rejectingDecidesOnceAndPublishesNothing() {
        BulletSuggestion suggestion = stored("Built 15+ RESTful services with Spring Boot and PostgreSQL.");
        assertThat(service.reject(userId, suggestion.id()).status()).isEqualTo(SuggestionStatus.REJECTED);
        assertProblem(() -> service.reject(userId, suggestion.id()), HttpStatus.CONFLICT, "suggestion-decided");
        assertThat(bullet.text()).isEqualTo(ORIGINAL);
        verifyNoInteractions(changes);
    }

    @Test
    void anotherUsersSuggestionIsNotFound() {
        UUID id = UUID.randomUUID();
        when(suggestions.findByIdAndUserId(id, userId)).thenReturn(Optional.empty());
        assertProblem(() -> service.accept(userId, id, true), HttpStatus.NOT_FOUND, "not-found");
    }

    private SuggestionView propose(String text) {
        return service.propose(userId, List.of(new SuggestionInput(bullet.id(), null, null, text, "stronger verb")),
                SuggestionAuthor.AGENT).getFirst();
    }

    private BulletSuggestion stored(String text) {
        ArgumentCaptor<BulletSuggestion> saved = ArgumentCaptor.forClass(BulletSuggestion.class);
        propose(text);
        verify(suggestions, atLeastOnce()).save(saved.capture());
        BulletSuggestion suggestion = saved.getValue();
        when(suggestions.findByIdAndUserId(suggestion.id(), userId)).thenReturn(Optional.of(suggestion));
        return suggestion;
    }
}
