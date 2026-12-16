package com.jobradar.profile.application;

import com.jobradar.profile.domain.BulletSection;
import java.util.List;

/**
 * A bullet as a caller describes it. Null {@code tags}, {@code skills}, {@code metrics} or
 * {@code priority} mean "work it out": skills come from the dictionary, tags from the skills, metrics
 * from the numbers in the text.
 */
public record BulletInput(
        BulletSection section,
        String group,
        String text,
        List<String> tags,
        List<String> skills,
        List<String> metrics,
        Integer priority) {

    public static BulletInput of(BulletSection section, String group, String text) {
        return new BulletInput(section, group, text, null, null, null, null);
    }
}
