package com.jobradar.matching;

import com.jobradar.matching.config.MatchingProperties;
import com.jobradar.matching.domain.MatchingPreferences;
import com.jobradar.matching.domain.PostingSnapshot;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared test data. */
public final class Fixtures {

    public static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    private Fixtures() {}

    /** {@link #student()}, who has not agreed that the AI may read their CV. */
    public static MatchingPreferences privateStudent() {
        MatchingPreferences s = student();
        return new MatchingPreferences(s.roles(), s.levels(), s.cities(), s.remote(), s.jobTypes(), s.maxPostingAgeDays(),
                s.excludeKeywords(), s.titleKeywords(), s.maxYearsExperience(), s.timezone(), s.fields(), false);
    }

    /** A student graduating in 2027 who wants internships and full-time roles in Cairo, remote allowed, AI agreed to. */
    public static MatchingPreferences student() {
        return new MatchingPreferences(List.of("Backend Engineer"), List.of("INTERN", "JUNIOR"), List.of("Cairo"),
                List.of("REMOTE", "HYBRID", "ONSITE"), List.of("INTERNSHIP", "FULL_TIME"), 7, List.of(), List.of(), 2,
                "Africa/Cairo", List.of(), true);
    }

    public static PostingSnapshot posting(String title, String location, String remotePolicy, String description) {
        return new PostingSnapshot(UUID.randomUUID(), title, "Acme", location, remotePolicy, null, null, description,
                description == null ? 0 : description.length(), "greenhouse", 0.9, null, null, NOW, null);
    }

    /** A Cairo backend internship first seen {@code age} ago. */
    public static PostingSnapshot internship(Duration age) {
        return new PostingSnapshot(UUID.randomUUID(), "Backend Engineering Intern", "Acme", "Cairo, Egypt", "HYBRID",
                null, null, "Open to fresh graduates. Java and Spring Boot.", 46, "greenhouse", 0.9, null, null,
                NOW.minus(age), null);
    }

    public static MatchingProperties properties() {
        return new MatchingProperties(
                new MatchingProperties.Fit(0.30, 0.70, 5, 55),
                new MatchingProperties.Weights(0.4, 0.2, 0.4),
                new MatchingProperties.Rerank("fast", 200, 1000),
                Map.of("greenhouse", 0.7),
                0.5,
                new MatchingProperties.Clients(URI.create("http://profile"), URI.create("http://ingestion"),
                        URI.create("http://llm"), URI.create("http://ranker"), Duration.ofSeconds(1),
                        Duration.ofSeconds(5), Duration.ofSeconds(60)));
    }

    /** A unit vector along one axis, padded to 1024 dimensions. */
    public static float[] axis(int index) {
        float[] v = new float[1024];
        v[index] = 1f;
        return v;
    }
}
