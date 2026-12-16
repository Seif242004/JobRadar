package com.jobradar.profile.domain;

import java.util.List;

/** Everything on the CV header, as one replaceable value. */
public record HeaderValues(
        String fullName,
        String headline,
        String email,
        String phone,
        String location,
        List<Link> links,
        List<Education> education,
        List<String> languages,
        List<GroupDetail> groups) {

    public HeaderValues {
        fullName = Texts.blankToNull(fullName);
        headline = Texts.blankToNull(headline);
        email = Texts.blankToNull(email);
        phone = Texts.blankToNull(phone);
        location = Texts.blankToNull(location);
        links = links == null ? List.of() : List.copyOf(links);
        education = education == null ? List.of() : List.copyOf(education);
        languages = Texts.cleanList(languages);
        groups = groups == null ? List.of() : List.copyOf(groups);
    }

    public static HeaderValues empty() {
        return new HeaderValues(null, null, null, null, null, List.of(), List.of(), List.of(), List.of());
    }
}
