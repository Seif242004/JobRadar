package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A company the user wants to hear about first; matching boosts its postings. */
@Entity
@Table(name = "watchlist_entry")
public class WatchlistEntry {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "company_name", nullable = false)
    private String companyName;

    @Column(name = "careers_url")
    private String careersUrl;

    private String notes;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected WatchlistEntry() {}

    public static WatchlistEntry create(UUID id, UUID userId, String companyName, String careersUrl, String notes,
            Instant now) {
        WatchlistEntry entry = new WatchlistEntry();
        entry.id = id;
        entry.userId = userId;
        entry.createdAt = now;
        entry.update(companyName, careersUrl, notes, now);
        return entry;
    }

    public void update(String newCompanyName, String newCareersUrl, String newNotes, Instant now) {
        String name = Texts.blankToNull(newCompanyName);
        if (name == null) {
            throw new IllegalArgumentException("company name must not be blank");
        }
        this.companyName = name;
        this.careersUrl = Texts.blankToNull(newCareersUrl);
        this.notes = Texts.blankToNull(newNotes);
        this.updatedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public String companyName() {
        return companyName;
    }

    public String careersUrl() {
        return careersUrl;
    }

    public String notes() {
        return notes;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
