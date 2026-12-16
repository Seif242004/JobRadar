package com.jobradar.profile.api;

import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.Link;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The whole CV header; {@code PUT} replaces it. */
public record HeaderRequest(
        @Size(max = 120) String fullName,
        @Size(max = 200) String headline,
        @Email @Size(max = 200) String email,
        @Size(max = 40) @Pattern(regexp = "^[+\\d][\\d ().-]*$", message = "must be a phone number") String phone,
        @Size(max = 120) String location,
        @Size(max = 10) List<@Valid LinkItem> links,
        @Size(max = 10) List<@Valid EducationItem> education,
        @Size(max = 10) List<@NotBlank @Size(max = 60) String> languages,
        @Size(max = 50) List<@Valid GroupItem> groups) {

    public record LinkItem(
            @NotBlank @Size(max = 40) String label,
            @NotBlank @Size(max = 300) @Pattern(regexp = "^https?://\\S+$", message = "must be an http(s) URL") String url) {}

    public record EducationItem(
            @Size(max = 200) String school,
            @Size(max = 200) String degree,
            @Size(max = 40) String start,
            @Size(max = 40) String end,
            @Size(max = 500) String details) {}

    public record GroupItem(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 60) String dates,
            @Size(max = 200) String subtitle) {}

    HeaderValues toValues() {
        return new HeaderValues(fullName, headline, email, phone, location,
                links == null ? List.of() : links.stream().map(l -> new Link(l.label().strip(), l.url().strip())).toList(),
                education == null ? List.of() : education.stream()
                        .map(e -> new Education(e.school(), e.degree(), e.start(), e.end(), e.details())).toList(),
                languages,
                groups == null ? List.of() : groups.stream()
                        .map(g -> new GroupDetail(g.name().strip(), g.dates(), g.subtitle())).toList());
    }
}
