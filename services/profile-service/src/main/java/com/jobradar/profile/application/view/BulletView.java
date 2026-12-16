package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BulletView(
        UUID id,
        BulletSection section,
        String group,
        String text,
        List<String> tags,
        List<String> skills,
        List<String> metrics,
        int priority,
        int position,
        BulletStatus status,
        BulletSource source,
        Instant updatedAt) {

    public static BulletView of(Bullet b) {
        return new BulletView(b.id(), b.section(), b.groupName(), b.text(), b.tags(), b.skills(), b.metrics(),
                b.priority(), b.position(), b.status(), b.source(), b.updatedAt());
    }
}
