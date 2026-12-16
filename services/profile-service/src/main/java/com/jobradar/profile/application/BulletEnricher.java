package com.jobradar.profile.application;

import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.Texts;
import com.jobradar.profile.domain.validation.NumberTokens;
import com.jobradar.profile.domain.validation.SkillDictionary;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fills in what a caller left out of a bullet, so imported and agent bullets are as searchable as typed ones. */
@Component
public class BulletEnricher {

    private final SkillDictionary dictionary;

    public BulletEnricher(SkillDictionary dictionary) {
        this.dictionary = dictionary;
    }

    public BulletContent toContent(BulletInput input) {
        if (input.section() == null) {
            throw new IllegalArgumentException("section is required");
        }
        String text = input.text() == null ? "" : input.text();
        List<String> skills = input.skills() != null ? input.skills() : detectSkills(text);
        List<String> tags = input.tags() != null ? input.tags() : skills.stream().map(Texts::slug).toList();
        List<String> metrics = input.metrics() != null ? input.metrics() : NumberTokens.metrics(text);
        int priority = input.priority() == null ? BulletContent.DEFAULT_PRIORITY : input.priority();
        return new BulletContent(input.section(), input.group(), text, tags, skills, metrics, priority);
    }

    /** Canonical names of the dictionary skills a text mentions, in order of appearance. */
    public List<String> detectSkills(String text) {
        return dictionary.findIn(text).stream().map(m -> m.skill().canonical()).distinct().toList();
    }
}
