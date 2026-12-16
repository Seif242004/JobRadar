package com.jobradar.tailoring.domain.selection;

import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.text.Texts;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The lines that may be printed under the name. The model may pick one by reference, never write
 * one: the candidates are the header's own headline and the user's short summary-like bullets
 * (section {@code OTHER}, one line). So the headline obeys the same no-invention rule as the bullets.
 */
public record HeadlineOptions(List<Option> options) {

    /** Reference of the header's own headline. */
    public static final String HEADER = "header";

    static final int MAX_LENGTH = 140;

    /**
     * @param ref      {@link #HEADER} or the bullet ID
     * @param bulletId the bullet the line comes from, or null for the header's headline
     */
    public record Option(String ref, String text, UUID bulletId) {}

    public HeadlineOptions {
        options = List.copyOf(options);
    }

    public static HeadlineOptions of(Profile profile) {
        List<Option> options = new ArrayList<>();
        String headline = Texts.collapse(profile.header().headline());
        if (!headline.isEmpty()) {
            options.add(new Option(HEADER, headline, null));
        }
        for (ProfileBullet bullet : profile.selectableBullets()) {
            if (bullet.section() == BulletSection.OTHER && bullet.text().length() <= MAX_LENGTH
                    && !bullet.text().contains("\n")) {
                options.add(new Option(bullet.id().toString(), bullet.text(), bullet.id()));
            }
        }
        return new HeadlineOptions(options);
    }

    public Optional<Option> find(String ref) {
        return ref == null ? Optional.empty() : options.stream().filter(o -> o.ref().equals(ref)).findFirst();
    }

    /** The line printed when no choice was made: the header's own headline, if any. */
    public Optional<Option> defaultOption() {
        return find(HEADER);
    }

    public boolean isEmpty() {
        return options.isEmpty();
    }
}
