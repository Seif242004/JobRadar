package com.jobradar.profile.domain.validation;

import com.jobradar.profile.domain.Texts;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Everything the user has written about themselves, folded into one searchable text: bullet texts,
 * skills, tags, group names, the header (headline, education, languages) and track keywords. The
 * no-invention validator asks it "does the user already mention this?".
 */
public final class ProfileCorpus {

    private final String folded;

    private ProfileCorpus(String folded) {
        this.folded = folded;
    }

    public static ProfileCorpus of(Collection<String> pieces) {
        StringBuilder sb = new StringBuilder();
        for (String piece : pieces) {
            if (piece != null && !piece.isBlank()) {
                // A separator that is never part of a word keeps "Java" + "Script" from joining.
                sb.append(Texts.fold(piece)).append(" \n ");
            }
        }
        return new ProfileCorpus(sb.toString());
    }

    public static ProfileCorpus of(String... pieces) {
        return of(List.of(pieces));
    }

    /** Whether the term occurs as a whole word (case- and accent-insensitive). */
    public boolean mentions(String term) {
        String foldedTerm = Texts.fold(term).strip();
        if (foldedTerm.isEmpty()) {
            return true;
        }
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(foldedTerm) + "(?![\\p{L}\\p{N}+#])")
                .matcher(folded)
                .find();
    }

    /** Whether any spelling of a dictionary skill occurs. */
    public boolean mentions(SkillDictionary.Skill skill) {
        return skill.occursIn(folded);
    }

    /** The identities of every number anywhere in the profile. */
    public java.util.Set<String> numbers() {
        return NumberTokens.identities(folded);
    }
}
