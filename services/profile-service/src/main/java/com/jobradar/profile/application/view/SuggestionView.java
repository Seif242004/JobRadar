package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSuggestion;
import com.jobradar.profile.domain.SuggestionAuthor;
import com.jobradar.profile.domain.SuggestionFlag;
import com.jobradar.profile.domain.SuggestionStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A suggestion with everything the review screen needs: the diff, the reason and the warnings. */
public record SuggestionView(
        UUID id,
        UUID bulletId,
        BulletSection section,
        String group,
        String originalText,
        String proposedText,
        String rationale,
        List<SuggestionFlag> flags,
        List<String> flagDetails,
        SuggestionStatus status,
        SuggestionAuthor createdBy,
        Instant createdAt,
        Instant decidedAt) {

    public static SuggestionView of(BulletSuggestion s) {
        return new SuggestionView(s.id(), s.bulletId(), s.section(), s.groupName(), s.originalText(),
                s.proposedText(), s.rationale(), s.flags().stream().sorted().toList(), s.flagDetails(), s.status(),
                s.createdBy(), s.createdAt(), s.decidedAt());
    }
}
