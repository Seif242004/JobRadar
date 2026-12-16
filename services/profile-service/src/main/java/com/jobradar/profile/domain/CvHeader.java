package com.jobradar.profile.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** The fixed top part of every CV: contact details, links, education and languages. */
@Entity
@Table(name = "cv_header")
public class CvHeader {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "full_name")
    private String fullName;

    private String headline;
    private String email;
    private String phone;
    private String location;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Link> links = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Education> education = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private List<String> languages = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "group_details", nullable = false)
    private List<GroupDetail> groups = new ArrayList<>();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected CvHeader() {}

    /** A header in memory; production rows are provisioned with SQL, empty, like this one. */
    public static CvHeader create(UUID userId, HeaderValues values, Instant now) {
        CvHeader header = new CvHeader();
        header.userId = userId;
        header.replace(values, now);
        return header;
    }

    public void replace(HeaderValues values, Instant now) {
        this.fullName = values.fullName();
        this.headline = values.headline();
        this.email = values.email();
        this.phone = values.phone();
        this.location = values.location();
        this.links = new ArrayList<>(values.links());
        this.education = new ArrayList<>(values.education());
        this.languages = new ArrayList<>(values.languages());
        this.groups = new ArrayList<>(values.groups());
        this.updatedAt = now;
    }

    /**
     * Fills only what is still empty, so an import never overwrites what the user typed. Links are
     * merged by URL. Returns whether anything changed.
     */
    public boolean fillMissing(HeaderValues found, Instant now) {
        HeaderValues current = values();
        Map<String, Link> mergedLinks = new LinkedHashMap<>();
        current.links().forEach(l -> mergedLinks.put(key(l.url()), l));
        found.links().forEach(l -> mergedLinks.putIfAbsent(key(l.url()), l));
        Map<String, GroupDetail> mergedGroups = new LinkedHashMap<>();
        current.groups().forEach(g -> mergedGroups.put(key(g.name()), g));
        found.groups().forEach(g -> mergedGroups.putIfAbsent(key(g.name()), g));
        HeaderValues merged = new HeaderValues(
                firstNonNull(current.fullName(), found.fullName()),
                firstNonNull(current.headline(), found.headline()),
                firstNonNull(current.email(), found.email()),
                firstNonNull(current.phone(), found.phone()),
                firstNonNull(current.location(), found.location()),
                List.copyOf(mergedLinks.values()),
                current.education().isEmpty() ? found.education() : current.education(),
                current.languages().isEmpty() ? found.languages() : current.languages(),
                List.copyOf(mergedGroups.values()));
        if (merged.equals(current)) {
            return false;
        }
        replace(merged, now);
        return true;
    }

    public HeaderValues values() {
        return new HeaderValues(fullName, headline, email, phone, location, links, education, languages, groups);
    }

    /** The minimum a CV needs on top: who you are and how to reach you. */
    public boolean isComplete() {
        return fullName != null && email != null;
    }

    public UUID userId() {
        return userId;
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }

    private static String key(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT).replaceAll("/+$", "");
    }
}
