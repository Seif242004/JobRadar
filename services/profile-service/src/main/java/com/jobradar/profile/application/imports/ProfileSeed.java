package com.jobradar.profile.application.imports;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDate;
import java.util.List;

/**
 * The v1 seed file format ({@code legacy/v1/seed/profile.example.json}), kept so existing users can
 * move their profile over unchanged. Bullets are grouped by entry (one job, one project, one skills
 * row) as on the CV they were written from.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProfileSeed(
        String email, Integer dailyApplyCap, Preferences preferences, Cv cv, List<Entry> entries) {

    public ProfileSeed {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Preferences(
            List<String> roles, List<String> cities, Boolean remote, List<String> jobTypes, LocalDate graduationDate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Cv(String name, String headline, List<Contact> contacts, List<Education> education,
            String languages) {}

    /** @param url link target, {@code mailto:}/{@code tel:} for contacts, or null for plain text such as the city */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Contact(String text, String url) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Education(String title, String dates, String context) {}

    /**
     * @param section {@code experience}, {@code project}, {@code skill} …
     * @param tags    technologies of the entry; become each bullet's skills
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(
            String section, String title, String dates, String context, List<String> tags, List<Bullet> bullets) {

        public Entry {
            tags = tags == null ? List.of() : List.copyOf(tags);
            bullets = bullets == null ? List.of() : List.copyOf(bullets);
        }
    }

    /** @param verify the user still has to confirm the wording: imported as a draft */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Bullet(String text, boolean verify) {}
}
