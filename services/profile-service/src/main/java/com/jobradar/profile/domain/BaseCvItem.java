package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of {@code base_cv_bullet}. The explicit position (instead of a JPA order column) tolerates
 * gaps, so a bullet removed by a database cascade never turns into a null list element.
 */
@Embeddable
public class BaseCvItem {

    @Column(name = "bullet_id", nullable = false)
    private UUID bulletId;

    @Column(name = "position", nullable = false)
    private int position;

    protected BaseCvItem() {}

    BaseCvItem(UUID bulletId, int position) {
        this.bulletId = bulletId;
        this.position = position;
    }

    public UUID bulletId() {
        return bulletId;
    }

    public int position() {
        return position;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BaseCvItem other && bulletId.equals(other.bulletId) && position == other.position;
    }

    @Override
    public int hashCode() {
        return Objects.hash(bulletId, position);
    }
}
