package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** See {@link TrackValues}. */
@Entity
@Table(name = "track")
public class Track {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String name;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> roles = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> keywords = new ArrayList<>();

    @Column(name = "base_cv_id")
    private UUID baseCvId;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Track() {}

    public static Track create(UUID id, UUID userId, TrackValues values, Instant now) {
        Track track = new Track();
        track.id = id;
        track.userId = userId;
        track.createdAt = now;
        track.update(values, now);
        return track;
    }

    public void update(TrackValues values, Instant now) {
        this.name = values.name();
        this.roles = new ArrayList<>(values.roles());
        this.keywords = new ArrayList<>(values.keywords());
        this.baseCvId = values.baseCvId();
        this.active = values.active();
        this.updatedAt = now;
    }

    /** The base CV was deleted; the track stays and simply has none. */
    public void detachBaseCv(Instant now) {
        this.baseCvId = null;
        this.updatedAt = now;
    }

    public TrackValues values() {
        return new TrackValues(name, roles, keywords, baseCvId, active);
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID baseCvId() {
        return baseCvId;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
