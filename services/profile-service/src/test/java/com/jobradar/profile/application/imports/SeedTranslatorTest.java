package com.jobradar.profile.application.imports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.Link;
import com.jobradar.profile.domain.PreferenceValues;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Uses the very file v1 shipped as its example, so the v1 format stays importable. */
class SeedTranslatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);

    private final SeedTranslator translator = new SeedTranslator();
    private ProfileSeed seed;

    @BeforeEach
    void readExample() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/seed/profile.example.json")) {
            seed = JsonMapper.builder().build().readValue(in, ProfileSeed.class);
        }
    }

    @Test
    void mapsTheCvHeader() {
        HeaderValues header = translator.header(seed);
        assertThat(header.fullName()).isEqualTo("Your Name");
        assertThat(header.headline()).isEqualTo("B.Sc. Computer Engineering · Example University");
        assertThat(header.email()).isEqualTo("you@example.com");
        assertThat(header.location()).isEqualTo("Cairo, Egypt");
        assertThat(header.links()).containsExactly(new Link("GitHub", "https://github.com/you"));
        assertThat(header.education()).containsExactly(new Education("Example University",
                "B.Sc. Computer Engineering", "2022", "Present", "Expected Graduation: 2027"));
        assertThat(header.languages()).containsExactly("Arabic (Native)", "English (Fluent)");
        assertThat(header.groups()).containsExactly(
                new GroupDetail("Software Engineering Intern · Example Co", "Jul 2026 – Aug 2026", "Payments Team"),
                new GroupDetail("Languages", null, null));
    }

    @Test
    void mapsPreferencesOnTopOfTheCurrentOnes() {
        PreferenceValues prefs = translator.preferences(seed, PreferenceValues.defaults(), TODAY);
        assertThat(prefs.roles()).containsExactly("Backend Engineer");
        assertThat(prefs.cities()).containsExactly("Cairo");
        assertThat(prefs.remote()).containsExactlyInAnyOrder(RemotePolicy.REMOTE, RemotePolicy.HYBRID, RemotePolicy.ONSITE);
        assertThat(prefs.jobTypes()).containsExactlyInAnyOrder(JobType.INTERNSHIP, JobType.FULL_TIME);
        // Graduating in 2027: entry level, and internships are wanted.
        assertThat(prefs.levels()).containsExactlyInAnyOrder(Level.INTERN, Level.JUNIOR);
        assertThat(prefs.dailyApplicationCap()).isEqualTo(5);
        assertThat(prefs.maxPostingAgeDays()).isEqualTo(21);
        assertThat(prefs.timezone()).isEqualTo("Africa/Cairo");
    }

    @Test
    void experiencedUsersKeepTheirLevels() {
        assertThat(SeedTranslator.isEntryLevel(LocalDate.of(2020, 6, 30), TODAY)).isFalse();
        assertThat(SeedTranslator.isEntryLevel(LocalDate.of(2025, 6, 30), TODAY)).isTrue();
        assertThat(SeedTranslator.isEntryLevel(null, TODAY)).isTrue();
    }

    @Test
    void mapsEntriesToBulletsWithSkillsAndMetrics() {
        List<SeedTranslator.SeedBullet> bullets = translator.bullets(seed);
        assertThat(bullets).hasSize(2);
        SeedTranslator.SeedBullet first = bullets.getFirst();
        assertThat(first.draft()).isFalse();
        assertThat(first.content().section()).isEqualTo(BulletSection.EXPERIENCE);
        assertThat(first.content().group()).isEqualTo("Software Engineering Intern · Example Co");
        assertThat(first.content().skills()).containsExactly("Spring Boot", "PostgreSQL");
        assertThat(first.content().tags()).containsExactly("spring-boot", "postgresql");
        assertThat(first.content().metrics()).containsExactly("15+");
        assertThat(bullets.get(1).content().section()).isEqualTo(BulletSection.SKILL);
    }

    @Test
    void bulletsToVerifyBecomeDraftsWithAVerifyTag() {
        ProfileSeed withVerify = new ProfileSeed(null, null, null, null, List.of(new ProfileSeed.Entry(
                "projects", "JobRadar", null, null, List.of("Java"),
                List.of(new ProfileSeed.Bullet("Shipped it", true)))));
        SeedTranslator.SeedBullet bullet = translator.bullets(withVerify).getFirst();
        assertThat(bullet.draft()).isTrue();
        assertThat(bullet.content().section()).isEqualTo(BulletSection.PROJECT);
        assertThat(bullet.content().tags()).containsExactly("java", "verify");
    }
}
