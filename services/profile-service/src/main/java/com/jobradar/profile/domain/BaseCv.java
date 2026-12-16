package com.jobradar.profile.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/**
 * A named, ordered selection of bullets ("Backend", "ML"): the starting point tailoring adapts to a
 * posting, and what the ATS report scores when no tailored version exists yet.
 */
@Entity
@Table(name = "base_cv")
public class BaseCv {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String name;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "base_cv_bullet", joinColumns = @JoinColumn(name = "base_cv_id"))
    @OrderBy("position")
    private List<BaseCvItem> items = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected BaseCv() {}

    public static BaseCv create(UUID id, UUID userId, String name, List<UUID> bulletIds, Instant now) {
        BaseCv cv = new BaseCv();
        cv.id = id;
        cv.userId = userId;
        cv.createdAt = now;
        cv.rename(name, now);
        cv.setBullets(bulletIds, now);
        return cv;
    }

    public void rename(String newName, Instant now) {
        String clean = Texts.blankToNull(newName);
        if (clean == null) {
            throw new IllegalArgumentException("base CV name must not be blank");
        }
        this.name = clean;
        this.updatedAt = now;
    }

    /** Replaces the selection; duplicates keep their first position. */
    public void setBullets(List<UUID> bulletIds, Instant now) {
        List<BaseCvItem> next = new ArrayList<>();
        int position = 0;
        for (UUID bulletId : new LinkedHashSet<>(bulletIds == null ? List.of() : bulletIds)) {
            next.add(new BaseCvItem(bulletId, position++));
        }
        // Replace the contents rather than the list instance: Hibernate tracks the collection wrapper.
        items.clear();
        items.addAll(next);
        updatedAt = now;
    }

    /** Drops a bullet (it was deleted) and closes the gap. Returns whether it was part of this CV. */
    public boolean removeBullet(UUID bulletId, Instant now) {
        List<UUID> ids = bulletIds();
        if (!ids.remove(bulletId)) {
            return false;
        }
        setBullets(ids, now);
        return true;
    }

    public List<UUID> bulletIds() {
        return items.stream()
                .sorted(Comparator.comparingInt(BaseCvItem::position))
                .map(BaseCvItem::bulletId)
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public String name() {
        return name;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
