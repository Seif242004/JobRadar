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
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One CV line with a stable ID. Tailored CV versions reference bullets by ID, so the ID never changes
 * when the text is edited; deleting is an explicit user action.
 */
@Entity
@Table(name = "bullet")
public class Bullet {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BulletSection section;

    @Column(name = "group_name")
    private String groupName;

    @Column(nullable = false)
    private String text;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> tags = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> skills = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> metrics = new ArrayList<>();

    @Column(nullable = false)
    private int priority;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BulletStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BulletSource source;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Bullet() {}

    public static Bullet create(UUID id, UUID userId, BulletContent content, BulletStatus status,
            BulletSource source, int position, Instant now) {
        if (status == BulletStatus.ARCHIVED) {
            throw new IllegalArgumentException("a bullet cannot be created archived");
        }
        Bullet bullet = new Bullet();
        bullet.id = id;
        bullet.userId = userId;
        bullet.status = status;
        bullet.source = source;
        bullet.position = position;
        bullet.createdAt = now;
        bullet.write(content, now);
        return bullet;
    }

    public void edit(BulletContent content, Instant now) {
        requireNotArchived();
        write(content, now);
    }

    /** Applies an accepted suggestion's wording; tags, skills and priority stay as they were. */
    public void rewrite(String newText, List<String> newMetrics, Instant now) {
        edit(content().withText(newText, newMetrics), now);
    }

    /** A draft the user has reviewed becomes part of the profile. */
    public void confirm(Instant now) {
        if (status != BulletStatus.DRAFT) {
            throw new IllegalStateException("only drafts can be confirmed, bullet " + id + " is " + status);
        }
        status = BulletStatus.ACTIVE;
        updatedAt = now;
    }

    public void archive(Instant now) {
        if (status != BulletStatus.ARCHIVED) {
            status = BulletStatus.ARCHIVED;
            updatedAt = now;
        }
    }

    public void restore(Instant now) {
        if (status == BulletStatus.ARCHIVED) {
            status = BulletStatus.ACTIVE;
            updatedAt = now;
        }
    }

    public void moveTo(int newPosition, Instant now) {
        if (position != newPosition) {
            position = newPosition;
            updatedAt = now;
        }
    }

    public BulletContent content() {
        return new BulletContent(section, groupName, text, tags, skills, metrics, priority);
    }

    public boolean isActive() {
        return status == BulletStatus.ACTIVE;
    }

    public boolean isDraft() {
        return status == BulletStatus.DRAFT;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public BulletSection section() {
        return section;
    }

    public String groupName() {
        return groupName;
    }

    public String text() {
        return text;
    }

    public List<String> tags() {
        return List.copyOf(tags);
    }

    public List<String> skills() {
        return List.copyOf(skills);
    }

    public List<String> metrics() {
        return List.copyOf(metrics);
    }

    public int priority() {
        return priority;
    }

    public int position() {
        return position;
    }

    public BulletStatus status() {
        return status;
    }

    public BulletSource source() {
        return source;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    private void write(BulletContent content, Instant now) {
        this.section = content.section();
        this.groupName = content.group();
        this.text = content.text();
        this.tags = new ArrayList<>(content.tags());
        this.skills = new ArrayList<>(content.skills());
        this.metrics = new ArrayList<>(content.metrics());
        this.priority = content.priority();
        this.updatedAt = now;
    }

    private void requireNotArchived() {
        if (status == BulletStatus.ARCHIVED) {
            throw new IllegalStateException("bullet " + id + " is archived; restore it before editing");
        }
    }
}
