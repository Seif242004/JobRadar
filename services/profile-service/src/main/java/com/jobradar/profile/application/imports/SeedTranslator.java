package com.jobradar.profile.application.imports;

import com.jobradar.contracts.events.RemotePolicy;
import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.JobType;
import com.jobradar.profile.domain.Level;
import com.jobradar.profile.domain.Link;
import com.jobradar.profile.domain.LinkLabels;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Texts;
import com.jobradar.profile.domain.validation.NumberTokens;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Maps the v1 seed format onto the v2 model. Pure: no I/O, so every mapping rule is unit-tested.
 *
 * <ul>
 *   <li>Contacts: {@code mailto:} becomes the email, {@code tel:} the phone, web URLs labelled links,
 *       and the first plain-text contact (v1 put the city there) the location.</li>
 *   <li>Education titles "Degree · School" split into degree and school; "2022 – Present" into start
 *       and end.</li>
 *   <li>{@code remote: true} accepts every remote policy; false means on-site or hybrid.</li>
 *   <li>v1's entry-level rule (graduating, or graduated less than two years ago) becomes the levels
 *       INTERN/JUNIOR.</li>
 *   <li>Each entry's tags become its bullets' skills; {@code verify} bullets become drafts.</li>
 * </ul>
 */
public final class SeedTranslator {

    static final String VERIFY_TAG = "verify";

    /** One bullet of the seed and whether it may go live straight away. */
    public record SeedBullet(BulletContent content, boolean draft) {}

    public HeaderValues header(ProfileSeed seed) {
        ProfileSeed.Cv cv = seed.cv();
        String email = Texts.blankToNull(seed.email());
        String phone = null;
        String location = null;
        List<Link> links = new ArrayList<>();
        List<Education> education = new ArrayList<>();
        List<String> languages = List.of();
        String name = null;
        String headline = null;
        if (cv != null) {
            name = cv.name();
            headline = cv.headline();
            for (ProfileSeed.Contact contact : cv.contacts() == null ? List.<ProfileSeed.Contact>of() : cv.contacts()) {
                String url = Texts.blankToNull(contact.url());
                String text = Texts.blankToNull(contact.text());
                if (url != null && url.startsWith("mailto:")) {
                    email = email != null ? email : url.substring("mailto:".length());
                } else if (url != null && url.startsWith("tel:")) {
                    phone = phone != null ? phone : url.substring("tel:".length());
                } else if (url != null) {
                    links.add(new Link(LinkLabels.forUrl(url), url));
                } else if (text != null && location == null) {
                    location = text;
                }
            }
            for (ProfileSeed.Education e : cv.education() == null ? List.<ProfileSeed.Education>of() : cv.education()) {
                education.add(education(e));
            }
            languages = splitLanguages(cv.languages());
        }
        List<GroupDetail> groups = seed.entries().stream()
                .filter(e -> Texts.blankToNull(e.title()) != null)
                .map(e -> new GroupDetail(Texts.collapse(e.title()), Texts.blankToNull(e.dates()),
                        Texts.blankToNull(e.context())))
                .toList();
        return new HeaderValues(name, headline, email, phone, location, links, education, languages, groups);
    }

    /** The seed's search preferences on top of the current values for everything v1 did not have. */
    public PreferenceValues preferences(ProfileSeed seed, PreferenceValues current, LocalDate today) {
        ProfileSeed.Preferences p = seed.preferences();
        int cap = seed.dailyApplyCap() == null || seed.dailyApplyCap() < 1
                ? current.dailyApplicationCap() : seed.dailyApplyCap();
        if (p == null) {
            return withCap(current, cap);
        }
        Set<JobType> jobTypes = EnumSet.noneOf(JobType.class);
        if (p.jobTypes() != null) {
            p.jobTypes().forEach(label -> JobType.fromLabel(label).ifPresent(jobTypes::add));
        }
        Set<RemotePolicy> remote = p.remote() == null ? current.remote()
                : Boolean.TRUE.equals(p.remote())
                        ? EnumSet.of(RemotePolicy.REMOTE, RemotePolicy.HYBRID, RemotePolicy.ONSITE)
                        : EnumSet.of(RemotePolicy.ONSITE, RemotePolicy.HYBRID);
        Set<Level> levels = current.levels();
        if (isEntryLevel(p.graduationDate(), today)) {
            levels = jobTypes.contains(JobType.INTERNSHIP)
                    ? EnumSet.of(Level.INTERN, Level.JUNIOR) : EnumSet.of(Level.JUNIOR);
        }
        return new PreferenceValues(
                p.roles() == null ? current.roles() : p.roles(),
                levels,
                p.cities() == null ? current.cities() : p.cities(),
                remote,
                jobTypes.isEmpty() ? current.jobTypes() : jobTypes,
                current.maxPostingAgeDays(),
                current.excludeKeywords(),
                current.timezone(),
                cap,
                current.fields(),
                current.aiConsent());
    }

    public List<SeedBullet> bullets(ProfileSeed seed) {
        List<SeedBullet> out = new ArrayList<>();
        for (ProfileSeed.Entry entry : seed.entries()) {
            BulletSection section = BulletSection.fromLabel(entry.section());
            for (ProfileSeed.Bullet bullet : entry.bullets()) {
                if (Texts.blankToNull(bullet.text()) == null) {
                    continue;
                }
                List<String> tags = new ArrayList<>(entry.tags().stream().map(Texts::slug).toList());
                if (bullet.verify()) {
                    tags.add(VERIFY_TAG);
                }
                BulletContent content = new BulletContent(section, entry.title(), bullet.text(), tags, entry.tags(),
                        NumberTokens.metrics(bullet.text()), BulletContent.DEFAULT_PRIORITY);
                out.add(new SeedBullet(content, bullet.verify()));
            }
        }
        return out;
    }

    /** v1 rule: no graduation date, still studying, or graduated less than two years ago. */
    static boolean isEntryLevel(LocalDate graduationDate, LocalDate today) {
        return graduationDate == null || graduationDate.plusYears(2).isAfter(today);
    }

    static Education education(ProfileSeed.Education e) {
        String title = Texts.collapse(e.title());
        String degree = title;
        String school = null;
        String[] parts = title.split("\\s+[\u00B7|]\\s+|\\s+[\u2014\u2013-]\\s+|,\\s+", 2);
        if (parts.length == 2) {
            degree = parts[0];
            school = parts[1];
        }
        String start = null;
        String end = null;
        Optional<String> dates = Optional.ofNullable(Texts.blankToNull(e.dates()));
        if (dates.isPresent()) {
            String[] range = dates.get().split("\\s*(?:[\u2013\u2014-]|\\bto\\b)\\s*", 2);
            start = Texts.blankToNull(range[0]);
            end = range.length == 2 ? Texts.blankToNull(range[1]) : null;
        }
        return new Education(school, Texts.blankToNull(degree), start, end, Texts.blankToNull(e.context()));
    }

    private static List<String> splitLanguages(String languages) {
        if (languages == null || languages.isBlank()) {
            return List.of();
        }
        return Texts.cleanList(List.of(languages.split("\\s*[,;\u00B7|]\\s*")));
    }

    private static PreferenceValues withCap(PreferenceValues v, int cap) {
        return new PreferenceValues(v.roles(), v.levels(), v.cities(), v.remote(), v.jobTypes(),
                v.maxPostingAgeDays(), v.excludeKeywords(), v.timezone(), cap, v.fields(), v.aiConsent());
    }
}
