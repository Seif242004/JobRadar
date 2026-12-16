package com.jobradar.tailoring.domain.cv;

import com.jobradar.tailoring.domain.cv.CvDocument.Contact;
import com.jobradar.tailoring.domain.cv.CvDocument.CvSection;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.Entry;
import com.jobradar.tailoring.domain.cv.CvDocument.LinesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.CvHeader;
import com.jobradar.tailoring.domain.profile.CvHeader.GroupDetail;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.text.Texts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds the CV document from the user's profile and a validated list of bullet IDs (ported from v1).
 *
 * <p><b>This class is where the no-invention guarantee is enforced.</b> Every string it puts in a
 * document is copied verbatim from the profile: the header's fields, a group's print details, or a
 * bullet's text. It takes no free text from anywhere else: the model's answer is only a list of IDs
 * (validated by {@code SelectionValidator}), and the headline is one of the profile's own lines. The
 * only words it adds are the fixed section headings.
 *
 * <p>Section order: Education, Experience, Projects, Skills (with the languages row), Awards,
 * Additional. Entries keep the user's order (the header's group list, then profile order); bullets
 * inside an entry keep the selection's relevance order; skill rows keep profile order.
 */
public final class CvComposer {

    public static final String EDUCATION = "Education";
    public static final String EXPERIENCE = "Experience";
    public static final String PROJECTS = "Projects";
    public static final String SKILLS = "Skills";
    public static final String AWARDS = "Awards";
    public static final String ADDITIONAL = "Additional";

    private CvComposer() {}

    /**
     * @param selectedIds validated bullet IDs, most relevant first; unknown or unconfirmed IDs are skipped
     * @param headline    the line under the name (one of {@code HeadlineOptions}), or null for none
     */
    public static CvDocument compose(Profile profile, List<UUID> selectedIds, String headline) {
        Map<UUID, ProfileBullet> byId = new LinkedHashMap<>();
        profile.selectableBullets().forEach(b -> byId.put(b.id(), b));
        List<ProfileBullet> selected = selectedIds.stream().distinct().map(byId::get).filter(Objects::nonNull).toList();
        CvHeader header = profile.header();

        List<CvSection> sections = new ArrayList<>();
        education(header, selected).ifPresent(sections::add);
        entries(EXPERIENCE, BulletSection.EXPERIENCE, header, selected, profile).ifPresent(sections::add);
        entries(PROJECTS, BulletSection.PROJECT, header, selected, profile).ifPresent(sections::add);
        skills(header, selected).ifPresent(sections::add);
        lines(AWARDS, BulletSection.AWARD, selected).ifPresent(sections::add);
        lines(ADDITIONAL, BulletSection.OTHER, selected).ifPresent(sections::add);

        String name = Texts.collapse(header.fullName());
        return new CvDocument(name, Texts.isBlank(headline) ? null : Texts.collapse(headline), contacts(header),
                sections, selected.stream().map(ProfileBullet::id).toList());
    }

    /** All text of the document, one item per line: what the ATS score reads for a CV not yet rendered. */
    public static String plainText(CvDocument document) {
        StringBuilder text = new StringBuilder();
        line(text, document.name());
        line(text, document.headline());
        line(text, String.join(" | ", document.contacts().stream().map(Contact::text).toList()));
        for (CvSection section : document.sections()) {
            line(text, section.title().toUpperCase(Locale.ROOT));
            switch (section) {
                case EntriesSection s -> s.entries().forEach(e -> {
                    line(text, Texts.isBlank(e.dates()) ? e.title() : e.title() + "  " + e.dates());
                    line(text, e.subtitle());
                    e.bullets().forEach(b -> line(text, b));
                });
                case SkillsSection s -> s.rows().forEach(r -> line(text, r));
                case LinesSection s -> s.lines().forEach(l -> line(text, l));
            }
        }
        return text.toString();
    }

    private static Optional<CvSection> education(CvHeader header, List<ProfileBullet> selected) {
        List<ProfileBullet> bullets = selected.stream().filter(b -> b.section() == BulletSection.EDUCATION).toList();
        List<Entry> entries = new ArrayList<>();
        List<ProfileBullet> attached = new ArrayList<>();
        for (CvHeader.Education e : header.education()) {
            String school = Texts.collapse(e.school());
            List<ProfileBullet> own = bullets.stream()
                    .filter(b -> b.group() != null && b.group().equalsIgnoreCase(school))
                    .toList();
            attached.addAll(own);
            List<String> lines = new ArrayList<>();
            if (!Texts.isBlank(e.details())) {
                lines.add(Texts.collapse(e.details()));
            }
            own.forEach(b -> lines.add(b.text()));
            entries.add(new Entry(school, dates(e.start(), e.end()), blankToNull(e.degree()), lines));
        }
        // Education bullets whose group is not a school in the header become entries of their own.
        entries.addAll(groupEntries(bullets.stream().filter(b -> !attached.contains(b)).toList(), header,
                List.of()));
        return entries.isEmpty() ? Optional.empty() : Optional.of(new EntriesSection(EDUCATION, entries));
    }

    private static Optional<CvSection> entries(String title, BulletSection section, CvHeader header,
            List<ProfileBullet> selected, Profile profile) {
        List<ProfileBullet> bullets = selected.stream().filter(b -> b.section() == section).toList();
        List<Entry> entries = groupEntries(bullets, header, profile.bullets());
        return entries.isEmpty() ? Optional.empty() : Optional.of(new EntriesSection(title, entries));
    }

    /**
     * Groups bullets by their group, ordered as the user ordered them: the header's group list first,
     * then the position of the group's first bullet in the profile.
     */
    private static List<Entry> groupEntries(List<ProfileBullet> bullets, CvHeader header, List<ProfileBullet> all) {
        Map<String, List<ProfileBullet>> byGroup = new LinkedHashMap<>();
        for (ProfileBullet bullet : bullets) {
            byGroup.computeIfAbsent(bullet.group() == null ? "" : bullet.group(), g -> new ArrayList<>()).add(bullet);
        }
        Comparator<String> userOrder = Comparator
                .comparingInt((String group) -> {
                    int index = header.groupIndex(group);
                    return index < 0 ? Integer.MAX_VALUE : index;
                })
                .thenComparingInt(group -> firstPosition(group, all.isEmpty() ? bullets : all));
        return byGroup.keySet().stream()
                .sorted(userOrder)
                .map(group -> {
                    GroupDetail detail = header.group(group).orElse(null);
                    List<String> lines = byGroup.get(group).stream().map(ProfileBullet::text).toList();
                    return new Entry(group, detail == null ? null : blankToNull(detail.dates()),
                            detail == null ? null : blankToNull(detail.subtitle()), lines);
                })
                .toList();
    }

    private static Optional<CvSection> skills(CvHeader header, List<ProfileBullet> selected) {
        List<String> rows = new ArrayList<>(selected.stream()
                .filter(b -> b.section() == BulletSection.SKILL)
                // Skill rows read best in the user's order, not in relevance order.
                .sorted(Comparator.comparingInt(ProfileBullet::position))
                .map(ProfileBullet::text)
                .toList());
        List<String> languages = header.languages().stream().map(Texts::collapse).filter(l -> !l.isEmpty()).toList();
        if (!languages.isEmpty()) {
            // Many skill rows already read "Languages: Java, SQL"; two rows with one label read as a mistake.
            boolean labelTaken = rows.stream().anyMatch(row -> row.regionMatches(true, 0, "Languages:", 0, 10));
            rows.add((labelTaken ? "Spoken languages: " : "Languages: ") + String.join(", ", languages));
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(new SkillsSection(SKILLS, rows));
    }

    private static Optional<CvSection> lines(String title, BulletSection section, List<ProfileBullet> selected) {
        List<String> lines = selected.stream().filter(b -> b.section() == section).map(ProfileBullet::text).toList();
        return lines.isEmpty() ? Optional.empty() : Optional.of(new LinesSection(title, lines));
    }

    private static List<Contact> contacts(CvHeader header) {
        List<Contact> contacts = new ArrayList<>();
        if (!Texts.isBlank(header.email())) {
            String email = Texts.collapse(header.email());
            contacts.add(new Contact(email, "mailto:" + email));
        }
        if (!Texts.isBlank(header.phone())) {
            String phone = Texts.collapse(header.phone());
            contacts.add(new Contact(phone, "tel:" + phone.replaceAll("[^+\\d]", "")));
        }
        if (!Texts.isBlank(header.location())) {
            contacts.add(new Contact(Texts.collapse(header.location()), null));
        }
        for (CvHeader.Link link : header.links()) {
            if (!Texts.isBlank(link.url())) {
                String url = Texts.collapse(link.url());
                // Printed without the scheme, the way people write it on paper; the PDF link keeps it.
                String printed = url.replaceFirst("^(?i)https?://(www\\.)?", "").replaceAll("/+$", "");
                contacts.add(new Contact(printed, url.matches("(?i)^https?://.*") ? url : "https://" + url));
            }
        }
        return contacts;
    }

    private static int firstPosition(String group, List<ProfileBullet> bullets) {
        return bullets.stream()
                .filter(b -> Objects.equals(b.group() == null ? "" : b.group(), group))
                .mapToInt(ProfileBullet::position).min().orElse(Integer.MAX_VALUE);
    }

    private static String dates(String start, String end) {
        String s = Texts.collapse(start);
        String e = Texts.collapse(end);
        if (s.isEmpty()) {
            return e.isEmpty() ? null : e;
        }
        return e.isEmpty() ? s : s + " – " + e;
    }

    private static String blankToNull(String value) {
        String clean = Texts.collapse(value);
        return clean.isEmpty() ? null : clean;
    }

    private static void line(StringBuilder text, String value) {
        if (!Texts.isBlank(value)) {
            text.append(value).append('\n');
        }
    }
}
