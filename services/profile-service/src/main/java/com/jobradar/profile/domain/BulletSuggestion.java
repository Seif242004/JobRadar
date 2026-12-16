package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A proposed rewrite of a bullet (or a proposed new bullet when {@code bulletId} is null). Nothing an
 * agent writes reaches the CV until the user accepts it here.
 *
 * <p>{@code originalText} is a snapshot of the bullet when the suggestion was made: the UI shows a diff
 * against it, and accepting is refused if the bullet has been edited since (the suggestion is stale).
 */
@Entity
@Table(name = "bullet_suggestion")
public class BulletSuggestion {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "bullet_id")
    private UUID bulletId;

    @Enumerated(EnumType.STRING)
    private BulletSection section;

    @Column(name = "group_name")
    private String groupName;

    @Column(name = "original_text")
    private String originalText;

    @Column(name = "proposed_text", nullable = false)
    private String proposedText;

    private String rationale;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> flags = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "flag_details", nullable = false)
    private List<String> flagDetails = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SuggestionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "created_by", nullable = false)
    private SuggestionAuthor createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Version
    private Long version;

    protected BulletSuggestion() {}

    /** A rewrite of an existing bullet. */
    public static BulletSuggestion rewrite(UUID id, Bullet bullet, String proposedText, String rationale,
            ValidationOutcome outcome, SuggestionAuthor author, Instant now) {
        BulletSuggestion s = base(id, bullet.userId(), proposedText, rationale, outcome, author, now);
        s.bulletId = bullet.id();
        s.section = bullet.section();
        s.groupName = bullet.groupName();
        s.originalText = bullet.text();
        return s;
    }

    /** A bullet the user does not have yet. */
    public static BulletSuggestion newBullet(UUID id, UUID userId, BulletSection section, String groupName,
            String proposedText, String rationale, ValidationOutcome outcome, SuggestionAuthor author, Instant now) {
        BulletSuggestion s = base(id, userId, proposedText, rationale, outcome, author, now);
        s.section = section;
        s.groupName = Texts.blankToNull(groupName);
        return s;
    }

    private static BulletSuggestion base(UUID id, UUID userId, String proposedText, String rationale,
            ValidationOutcome outcome, SuggestionAuthor author, Instant now) {
        String text = Texts.blankToNull(proposedText);
        if (text == null) {
            throw new IllegalArgumentException("proposed text must not be blank");
        }
        BulletSuggestion s = new BulletSuggestion();
        s.id = id;
        s.userId = userId;
        s.proposedText = text;
        s.rationale = Texts.blankToNull(rationale);
        s.flags = outcome.flags().stream().sorted().map(Enum::name)
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
        s.flagDetails = new ArrayList<>(outcome.details());
        s.status = SuggestionStatus.PENDING;
        s.createdBy = author;
        s.createdAt = now;
        return s;
    }

    public void accept(Instant now) {
        decide(SuggestionStatus.ACCEPTED, now);
    }

    public void reject(Instant now) {
        decide(SuggestionStatus.REJECTED, now);
    }

    private void decide(SuggestionStatus outcome, Instant now) {
        if (status != SuggestionStatus.PENDING) {
            throw new IllegalStateException("suggestion " + id + " was already " + status);
        }
        status = outcome;
        decidedAt = now;
    }

    public boolean isPending() {
        return status == SuggestionStatus.PENDING;
    }

    public boolean isFlagged() {
        return !flags.isEmpty();
    }

    public boolean isNewBullet() {
        return bulletId == null;
    }

    public Set<SuggestionFlag> flags() {
        EnumSet<SuggestionFlag> set = EnumSet.noneOf(SuggestionFlag.class);
        flags.forEach(f -> set.add(SuggestionFlag.valueOf(f)));
        return set;
    }

    public List<String> flagDetails() {
        return List.copyOf(flagDetails);
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID bulletId() {
        return bulletId;
    }

    public BulletSection section() {
        return section;
    }

    public String groupName() {
        return groupName;
    }

    public String originalText() {
        return originalText;
    }

    public String proposedText() {
        return proposedText;
    }

    public String rationale() {
        return rationale;
    }

    public SuggestionStatus status() {
        return status;
    }

    public SuggestionAuthor createdBy() {
        return createdBy;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant decidedAt() {
        return decidedAt;
    }
}
