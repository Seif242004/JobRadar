package com.jobradar.tailoring.domain.profile;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One bullet of the user's profile, exactly as profile-service holds it. Tailoring never changes a
 * bullet: it decides only whether, and in which order, the text appears on a CV.
 *
 * @param group    the job, project or skill category it belongs to (for example "Acme — Backend Intern")
 * @param priority 1 (lowest) to 5 (highest), set by the user
 * @param position the bullet's place in the profile; profile order is the user's own order
 */
public record ProfileBullet(UUID id, BulletSection section, String group, String text, List<String> tags,
        List<String> skills, int priority, int position, BulletStatus status, Instant updatedAt) {

    public ProfileBullet {
        Objects.requireNonNull(id, "id");
        section = section == null ? BulletSection.OTHER : section;
        group = group == null || group.isBlank() ? null : group.strip();
        text = text == null ? "" : text.strip();
        tags = tags == null ? List.of() : List.copyOf(tags);
        skills = skills == null ? List.of() : List.copyOf(skills);
        status = status == null ? BulletStatus.DRAFT : status;
    }

    /** Confirmed by the user and not empty: the only bullets that may be printed. */
    public boolean selectable() {
        return status == BulletStatus.ACTIVE && !text.isEmpty();
    }
}
