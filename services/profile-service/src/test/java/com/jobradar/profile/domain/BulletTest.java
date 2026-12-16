package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BulletTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    private static Bullet draft() {
        return Bullet.create(UUID.randomUUID(), UUID.randomUUID(),
                new BulletContent(BulletSection.EXPERIENCE, "Acme — Intern", "Built a thing", List.of(), List.of(),
                        List.of(), 3),
                BulletStatus.DRAFT, BulletSource.PDF_IMPORT, 0, NOW);
    }

    @Test
    void draftsBecomeActiveWhenConfirmed() {
        Bullet bullet = draft();
        bullet.confirm(NOW);
        assertThat(bullet.status()).isEqualTo(BulletStatus.ACTIVE);
        assertThatThrownBy(() -> bullet.confirm(NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void archivedBulletsCannotBeEditedUntilRestored() {
        Bullet bullet = draft();
        bullet.confirm(NOW);
        bullet.archive(NOW);
        assertThatThrownBy(() -> bullet.rewrite("New text", List.of(), NOW)).isInstanceOf(IllegalStateException.class);
        bullet.restore(NOW);
        bullet.rewrite("New text", List.of(), NOW);
        assertThat(bullet.text()).isEqualTo("New text");
        assertThat(bullet.status()).isEqualTo(BulletStatus.ACTIVE);
    }

    @Test
    void contentIsNormalisedAndValidated() {
        BulletContent content = new BulletContent(BulletSection.SKILL, "  ", "  Java,   SQL  ",
                List.of("java", "Java", " "), null, null, 3);
        assertThat(content.text()).isEqualTo("Java, SQL");
        assertThat(content.group()).isNull();
        assertThat(content.tags()).containsExactly("java");
        assertThatThrownBy(() -> new BulletContent(BulletSection.SKILL, null, " ", null, null, null, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BulletContent(BulletSection.SKILL, null, "x", null, null, null, 6))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cannotBeCreatedArchived() {
        assertThatThrownBy(() -> Bullet.create(UUID.randomUUID(), UUID.randomUUID(),
                new BulletContent(BulletSection.SKILL, null, "Java", null, null, null, 3),
                BulletStatus.ARCHIVED, BulletSource.MANUAL, 0, NOW)).isInstanceOf(IllegalArgumentException.class);
    }
}
