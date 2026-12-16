package com.jobradar.profile.domain.cv;

import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Link;
import java.util.List;

/**
 * What {@link CvTextParser} recovered from a CV's text.
 *
 * @param header  contact details found at the top of the CV
 * @param bullets candidate bullets in reading order; they become drafts the user reviews
 */
public record ParsedCv(Header header, List<Bullet> bullets) {

    public ParsedCv {
        bullets = List.copyOf(bullets);
    }

    /** Fields are null when not found. */
    public record Header(String fullName, String email, String phone, String location, List<Link> links,
            List<String> languages) {

        public Header {
            links = List.copyOf(links);
            languages = List.copyOf(languages);
        }
    }

    /** @param group the job or project heading the bullet appeared under, or null */
    public record Bullet(BulletSection section, String group, String text) {}
}
