package com.jobradar.profile.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.validation.SkillDictionary;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.springframework.http.HttpStatus;

/** Shared builders for the application-layer unit tests: a fixed clock, a small dictionary, real services over mocks. */
final class Fixtures {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final SkillDictionary DICTIONARY = SkillDictionary.of(
            "Java", "Spring Boot", "PostgreSQL|postgres", "Kubernetes|k8s", "Docker", "Redis", "!REST|restful",
            "Python", "SQL", "Kafka");

    private Fixtures() {}

    static BulletEnricher enricher() {
        return new BulletEnricher(DICTIONARY);
    }

    /** Repository mocks answer saves with the saved entity, as Spring Data does. */
    static void saveReturnsArgument(BulletRepository bullets) {
        lenient().when(bullets.save(any(Bullet.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    static BulletService bulletService(BulletRepository bullets, BaseCvRepository baseCvs,
            ProfileProvisioningService provisioning, ProfileChanges changes) {
        return new BulletService(bullets, baseCvs, enricher(), provisioning, changes, ProfileSettings.defaults(),
                CLOCK);
    }

    static Bullet bullet(UUID userId, BulletSection section, String text, BulletStatus status) {
        BulletContent content = new BulletContent(section, "Acme — Backend Intern", text, List.of(), List.of(),
                List.of(), BulletContent.DEFAULT_PRIORITY);
        return Bullet.create(UUID.randomUUID(), userId, content, status, BulletSource.MANUAL, 0, NOW);
    }

    static void assertProblem(ThrowingCallable call, HttpStatus status, String slug) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(status);
                    assertThat(e.type().toString()).endsWith("/" + slug);
                });
    }
}
