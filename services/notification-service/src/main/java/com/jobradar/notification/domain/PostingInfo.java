package com.jobradar.notification.domain;

import java.util.UUID;

/** The few posting fields a message mentions; fetched from ingestion-service when needed. */
public record PostingInfo(UUID id, String title, String companyName, String location) {

    /** "Backend Intern at Acme", with missing parts left out. */
    public String headline() {
        String t = title == null || title.isBlank() ? "A new posting" : title.strip();
        return companyName == null || companyName.isBlank() ? t : t + " at " + companyName.strip();
    }
}
