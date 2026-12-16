package com.jobradar.tailoring.domain.profile;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The fixed part of a CV, written by the user in profile-service: name, contact details, education,
 * languages, and the print details (dates, sub-heading) of each job or project group.
 */
public record CvHeader(String fullName, String headline, String email, String phone, String location,
        List<Link> links, List<Education> education, List<String> languages, List<GroupDetail> groups) {

    public CvHeader {
        links = links == null ? List.of() : List.copyOf(links);
        education = education == null ? List.of() : List.copyOf(education);
        languages = languages == null ? List.of() : List.copyOf(languages);
        groups = groups == null ? List.of() : List.copyOf(groups);
    }

    public static CvHeader empty() {
        return new CvHeader(null, null, null, null, null, null, null, null, null);
    }

    /** Print details of a group, matched by name ignoring case. */
    public Optional<GroupDetail> group(String name) {
        if (name == null) {
            return Optional.empty();
        }
        String key = name.strip().toLowerCase(Locale.ROOT);
        return groups.stream().filter(g -> g.name() != null && g.name().strip().toLowerCase(Locale.ROOT).equals(key))
                .findFirst();
    }

    /** Index of a group in the header's own list (the user's order), or -1. */
    public int groupIndex(String name) {
        return group(name).map(groups::indexOf).orElse(-1);
    }

    public record Link(String label, String url) {}

    public record Education(String school, String degree, String start, String end, String details) {}

    public record GroupDetail(String name, String dates, String subtitle) {}
}
