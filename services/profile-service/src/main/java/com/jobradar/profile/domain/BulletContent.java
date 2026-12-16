package com.jobradar.profile.domain;

import java.util.List;
import java.util.Objects;

/**
 * The user-editable part of a bullet.
 *
 * @param group    the heading the bullet belongs under, for example "Acme — Backend Intern"; null for
 *                 bullets that stand alone (most skills rows)
 * @param tags     lower-case keywords used for filtering and search
 * @param skills   technologies as printed, for example "Spring Boot"
 * @param metrics  numbers the bullet claims, for example "40%"; the no-invention validator compares them
 * @param priority 1 (lowest) to 5 (highest); tailoring keeps high-priority bullets when space is short
 */
public record BulletContent(
        BulletSection section,
        String group,
        String text,
        List<String> tags,
        List<String> skills,
        List<String> metrics,
        int priority) {

    public static final int MIN_PRIORITY = 1;
    public static final int MAX_PRIORITY = 5;
    public static final int DEFAULT_PRIORITY = 3;
    public static final int MAX_TEXT_LENGTH = 1000;

    public BulletContent {
        Objects.requireNonNull(section, "section");
        text = Texts.collapse(text);
        if (text.isEmpty()) {
            throw new IllegalArgumentException("bullet text must not be blank");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("bullet text must be at most " + MAX_TEXT_LENGTH + " characters");
        }
        group = Texts.blankToNull(group);
        tags = Texts.cleanList(tags);
        skills = Texts.cleanList(skills);
        metrics = Texts.cleanList(metrics);
        if (priority < MIN_PRIORITY || priority > MAX_PRIORITY) {
            throw new IllegalArgumentException("priority must be between 1 and 5");
        }
    }

    /** Same content with new wording and the metrics found in it. */
    public BulletContent withText(String newText, List<String> newMetrics) {
        return new BulletContent(section, group, newText, tags, skills, newMetrics, priority);
    }
}
