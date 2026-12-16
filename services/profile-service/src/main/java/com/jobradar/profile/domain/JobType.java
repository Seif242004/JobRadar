package com.jobradar.profile.domain;

import java.util.Locale;
import java.util.Optional;

/** Kind of contract the user accepts. */
public enum JobType {
    FULL_TIME,
    PART_TIME,
    INTERNSHIP,
    CONTRACT,
    FREELANCE;

    /** Parses v1 spellings such as {@code full-time} or {@code internship}; empty when unknown. */
    public static Optional<JobType> fromLabel(String label) {
        if (label == null || label.isBlank()) {
            return Optional.empty();
        }
        String key = label.strip().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        if (key.equals("INTERN")) {
            return Optional.of(INTERNSHIP);
        }
        for (JobType type : values()) {
            if (type.name().equals(key)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
