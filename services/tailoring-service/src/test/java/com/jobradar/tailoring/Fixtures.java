package com.jobradar.tailoring;

import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.ats.SkillDictionary;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.BulletStatus;
import com.jobradar.tailoring.domain.profile.CvHeader;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.profile.Track;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A realistic student profile and a backend posting, shared by the tests. */
public final class Fixtures {

    public static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
    public static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    public static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    public static final UUID POSTING = UUID.fromString("0193e0a0-0000-7000-8000-0000000000f1");

    public static final String ACME = "Acme — Backend Intern";
    public static final String FITCREW = "FitCrew";
    public static final String RAYTRACER = "Raytracer";

    public static final UUID E1 = id("e1");
    public static final UUID E2 = id("e2");
    public static final UUID E3 = id("e3");
    public static final UUID E4 = id("e4");
    public static final UUID P1 = id("a1");
    public static final UUID P2 = id("a2");
    public static final UUID P3 = id("a3");
    public static final UUID S1 = id("51");
    public static final UUID S2 = id("52");
    public static final UUID O1 = id("01");
    public static final UUID AW = id("aa");
    public static final UUID DRAFT = id("d1");

    public static final UUID BACKEND_CV = id("bc1");
    public static final UUID GRAPHICS_CV = id("bc2");

    private Fixtures() {}

    public static UUID id(String suffix) {
        String hex = "000000000000" + suffix;
        return UUID.fromString("0193e0a0-0000-7000-8000-" + hex.substring(hex.length() - 12));
    }

    public static CvHeader header() {
        return new CvHeader("Jane Doe", "Computer engineering student", "jane@example.com", "+20 100 000 0000",
                "Cairo, Egypt", List.of(new CvHeader.Link("GitHub", "https://github.com/janedoe")),
                List.of(new CvHeader.Education("German University in Cairo", "B.Sc. Computer Engineering", "2021",
                        "2026", "GPA 3.5")),
                List.of("Arabic (native)", "English (fluent)"),
                List.of(new CvHeader.GroupDetail(ACME, "Jun 2025 – Sep 2025", "Software Engineering Intern"),
                        new CvHeader.GroupDetail(FITCREW, "2024 – Present", null),
                        new CvHeader.GroupDetail(RAYTRACER, "2022", null)));
    }

    public static List<ProfileBullet> bullets() {
        List<ProfileBullet> bullets = new ArrayList<>();
        int position = 0;
        bullets.add(bullet(E1, BulletSection.EXPERIENCE, ACME,
                "Built Spring Boot REST APIs in Java backed by PostgreSQL", List.of("Java", "Spring Boot"), 5, position++));
        bullets.add(bullet(E2, BulletSection.EXPERIENCE, ACME,
                "Containerised four services with Docker and cut deploy time by 40%", List.of("Docker"), 4, position++));
        bullets.add(bullet(E3, BulletSection.EXPERIENCE, ACME, "Wrote integration tests with Testcontainers",
                List.of(), 3, position++));
        bullets.add(bullet(E4, BulletSection.EXPERIENCE, ACME, "Reviewed pull requests every week", List.of(), 1,
                position++));
        bullets.add(bullet(P1, BulletSection.PROJECT, FITCREW, "Shipped a React and Node.js PWA with 15 active users",
                List.of("React"), 4, position++));
        bullets.add(bullet(P2, BulletSection.PROJECT, FITCREW, "Designed the MongoDB schema", List.of(), 2, position++));
        bullets.add(bullet(P3, BulletSection.PROJECT, RAYTRACER, "Wrote a C++ ray tracer with OpenGL previews",
                List.of(), 3, position++));
        bullets.add(bullet(S1, BulletSection.SKILL, null, "Languages: Java, Python, C++, JavaScript", List.of(), 3,
                position++));
        bullets.add(bullet(S2, BulletSection.SKILL, null, "Backend: Spring Boot, PostgreSQL, Docker, Kafka", List.of(), 3,
                position++));
        bullets.add(bullet(O1, BulletSection.OTHER, null, "Backend developer focused on reliable Java services",
                List.of(), 3, position++));
        bullets.add(bullet(AW, BulletSection.AWARD, null, "Dean's list 2023", List.of(), 2, position++));
        bullets.add(new ProfileBullet(DRAFT, BulletSection.EXPERIENCE, ACME, "Led a team of 50 engineers at Google",
                List.of(), List.of("Kubernetes"), 5, position, BulletStatus.DRAFT, NOW));
        return bullets;
    }

    public static ProfileBullet bullet(UUID id, BulletSection section, String group, String text, List<String> skills,
            int priority, int position) {
        return new ProfileBullet(id, section, group, text, List.of(), skills, priority, position, BulletStatus.ACTIVE,
                NOW);
    }

    public static Profile profile() {
        return new Profile(USER, header(), bullets(),
                List.of(new BaseCv(BACKEND_CV, "Backend", id("71"), List.of(E1, E2, E3, P1, S1, S2)),
                        new BaseCv(GRAPHICS_CV, "Graphics", id("72"), List.of(P3, S1))),
                List.of(new Track(id("71"), "Backend", List.of("Backend Engineer"), List.of("java", "spring"),
                                BACKEND_CV, true),
                        new Track(id("72"), "Graphics", List.of("Graphics Engineer"), List.of("opengl"), GRAPHICS_CV,
                                true)), true);
    }

    public static Posting posting() {
        return new Posting(POSTING, "Backend Engineering Intern", "Initech", "Cairo, Egypt", """
                Initech builds Java services with Spring Boot on PostgreSQL. You will design REST APIs, write \
                automated tests and ship services with Docker. Kubernetes is a plus. Our backend services handle \
                payments; backend services must be reliable and automated tests run on every change.""", null);
    }

    public static SkillDictionary skills() {
        try (InputStream in = Fixtures.class.getResourceAsStream("/skills/skills.txt")) {
            return SkillDictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
