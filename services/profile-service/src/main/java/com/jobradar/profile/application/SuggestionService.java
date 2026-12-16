package com.jobradar.profile.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.application.port.SuggestionRepository;
import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.application.view.SuggestionView;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.BulletSuggestion;
import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.SuggestionAuthor;
import com.jobradar.profile.domain.SuggestionStatus;
import com.jobradar.profile.domain.Texts;
import com.jobradar.profile.domain.TrackValues;
import com.jobradar.profile.domain.ValidationOutcome;
import com.jobradar.profile.domain.validation.NoInventionValidator;
import com.jobradar.profile.domain.validation.NumberTokens;
import com.jobradar.profile.domain.validation.ProfileCorpus;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * User-approved CV improvements. The agent proposes, the no-invention validator annotates, the user
 * decides. Accepting a flagged suggestion is allowed (the user may know something the profile does
 * not say yet) but requires an explicit acknowledgement of the flags.
 */
@Service
public class SuggestionService {

    private final SuggestionRepository suggestions;
    private final BulletRepository bullets;
    private final CvHeaderRepository headers;
    private final PreferencesRepository preferences;
    private final TrackRepository tracks;
    private final BulletService bulletService;
    private final BulletEnricher enricher;
    private final NoInventionValidator validator;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public SuggestionService(SuggestionRepository suggestions, BulletRepository bullets, CvHeaderRepository headers,
            PreferencesRepository preferences, TrackRepository tracks, BulletService bulletService,
            BulletEnricher enricher, NoInventionValidator validator, ProfileProvisioningService provisioning,
            ProfileChanges changes, Clock clock) {
        this.suggestions = suggestions;
        this.bullets = bullets;
        this.headers = headers;
        this.preferences = preferences;
        this.tracks = tracks;
        this.bulletService = bulletService;
        this.enricher = enricher;
        this.validator = validator;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    /** Stores the agent's proposals as pending suggestions, each annotated with the validator's flags. */
    @Transactional
    public List<SuggestionView> propose(UUID userId, List<SuggestionInput> inputs, SuggestionAuthor author) {
        provisioning.ensureProfile(userId);
        ProfileCorpus corpus = corpus(userId);
        Instant now = clock.instant();
        List<SuggestionView> created = new ArrayList<>();
        for (SuggestionInput input : inputs) {
            String proposed = Texts.collapse(input.proposedText());
            BulletSuggestion suggestion;
            if (input.bulletId() != null) {
                Bullet bullet = bulletService.owned(userId, input.bulletId());
                if (bullet.status() == BulletStatus.ARCHIVED) {
                    throw ApiException.conflict("bullet-archived", "Bullet is archived",
                            "bullet " + bullet.id() + " is archived and cannot be improved");
                }
                if (bullet.text().equals(proposed)) {
                    throw ApiException.badRequest("suggestion-unchanged", "Suggestion changes nothing",
                            "the proposed text is identical to bullet " + bullet.id());
                }
                ValidationOutcome outcome = validator.validate(proposed, bullet.text(), corpus);
                suggestion = BulletSuggestion.rewrite(UuidV7.next(clock), bullet, proposed, input.rationale(), outcome,
                        author, now);
            } else {
                if (input.section() == null) {
                    throw ApiException.badRequest("section-required", "Section required",
                            "a suggestion for a new bullet must name its section");
                }
                ValidationOutcome outcome = validator.validate(proposed, null, corpus);
                suggestion = BulletSuggestion.newBullet(UuidV7.next(clock), userId, input.section(), input.group(),
                        proposed, input.rationale(), outcome, author, now);
            }
            created.add(SuggestionView.of(suggestions.save(suggestion)));
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<SuggestionView> list(UUID userId, SuggestionStatus status) {
        List<BulletSuggestion> found = status == null
                ? suggestions.findByUserIdOrderByCreatedAtDesc(userId)
                : suggestions.findByUserIdAndStatusOrderByCreatedAtDesc(userId, status);
        return found.stream().map(SuggestionView::of).toList();
    }

    /** Outcome of an accept: the decided suggestion and the bullet it produced or changed. */
    public record Accepted(SuggestionView suggestion, BulletView bullet) {}

    @Transactional
    public Accepted accept(UUID userId, UUID suggestionId, boolean acknowledgeFlags) {
        BulletSuggestion suggestion = pending(userId, suggestionId);
        if (suggestion.isFlagged() && !acknowledgeFlags) {
            throw ApiException.conflict("flags-not-acknowledged", "Suggestion has warnings",
                    "review the warnings (" + String.join("; ", suggestion.flagDetails())
                            + ") and accept again with acknowledgeFlags=true");
        }
        Instant now = clock.instant();
        Bullet bullet;
        if (suggestion.isNewBullet()) {
            BulletContent content = enricher.toContent(
                    BulletInput.of(suggestion.section(), suggestion.groupName(), suggestion.proposedText()));
            // The user wrote nothing but approved the wording: it goes live, attributed to the agent.
            bullet = bulletService.add(userId, content, BulletStatus.ACTIVE, BulletSource.AGENT);
        } else {
            bullet = bullets.findByIdAndUserId(suggestion.bulletId(), userId)
                    .orElseThrow(() -> ApiException.conflict("bullet-gone", "Bullet was deleted",
                            "the bullet this suggestion improves no longer exists"));
            if (!bullet.text().equals(suggestion.originalText())) {
                throw ApiException.conflict("suggestion-stale", "Bullet changed since the suggestion",
                        "the bullet was edited after this suggestion was made; ask for a new suggestion");
            }
            if (bullet.status() == BulletStatus.ARCHIVED) {
                throw ApiException.conflict("bullet-archived", "Bullet is archived",
                        "restore the bullet before accepting a suggestion for it");
            }
            bullet.rewrite(suggestion.proposedText(), NumberTokens.metrics(suggestion.proposedText()), now);
        }
        suggestion.accept(now);
        if (bullet.isActive()) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return new Accepted(SuggestionView.of(suggestion), BulletView.of(bullet));
    }

    @Transactional
    public SuggestionView reject(UUID userId, UUID suggestionId) {
        BulletSuggestion suggestion = pending(userId, suggestionId);
        suggestion.reject(clock.instant());
        return SuggestionView.of(suggestion);
    }

    private BulletSuggestion pending(UUID userId, UUID id) {
        BulletSuggestion suggestion = suggestions.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("Suggestion", id));
        if (!suggestion.isPending()) {
            throw ApiException.conflict("suggestion-decided", "Suggestion already decided",
                    "suggestion " + id + " was already " + suggestion.status().name().toLowerCase(java.util.Locale.ROOT));
        }
        return suggestion;
    }

    /** Everything the user has said about themselves; what a suggestion may draw on without a flag. */
    ProfileCorpus corpus(UUID userId) {
        List<String> pieces = new ArrayList<>();
        for (Bullet b : bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)) {
            pieces.add(b.text());
            pieces.add(b.groupName());
            pieces.addAll(b.skills());
            pieces.addAll(b.tags());
        }
        headers.findById(userId).map(h -> h.values()).ifPresent(h -> addHeader(pieces, h));
        preferences.findById(userId).ifPresent(p -> pieces.addAll(p.values().roles()));
        tracks.findByUserIdOrderByCreatedAtAsc(userId).forEach(t -> {
            TrackValues v = t.values();
            pieces.addAll(v.roles());
            pieces.addAll(v.keywords());
        });
        return ProfileCorpus.of(pieces);
    }

    private static void addHeader(List<String> pieces, HeaderValues h) {
        pieces.add(h.headline());
        pieces.add(h.location());
        pieces.addAll(h.languages());
        for (Education e : h.education()) {
            pieces.add(e.school());
            pieces.add(e.degree());
            pieces.add(e.details());
        }
        for (GroupDetail g : h.groups()) {
            pieces.add(g.name());
            pieces.add(g.subtitle());
        }
    }
}
