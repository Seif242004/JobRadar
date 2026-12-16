package com.jobradar.tailoring.domain.selection;

import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.Track;
import com.jobradar.tailoring.domain.text.Tokens;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Picks the base CV a tailored CV starts from when the user did not name one.
 *
 * <ol>
 *   <li>The base CV of the user's best matching active track: each of the track's roles whose words
 *       all appear in the posting title counts 3, each track keyword found in the title or
 *       description counts 1. Tracks are the user's own statement of what each CV is for.</li>
 *   <li>Otherwise the base CV with the best ATS score for the posting.</li>
 *   <li>Otherwise none: tailoring then draws on every confirmed bullet.</li>
 * </ol>
 */
public final class BaseCvChooser {

    static final int ROLE_WEIGHT = 3;
    static final int KEYWORD_WEIGHT = 1;

    private BaseCvChooser() {}

    public static Optional<BaseCv> choose(Profile profile, Posting posting, ToDoubleFunction<BaseCv> atsScore) {
        if (profile.baseCvs().isEmpty()) {
            return Optional.empty();
        }
        Set<String> title = new HashSet<>(Tokens.of(posting.title()));
        Set<String> all = new HashSet<>(title);
        all.addAll(Tokens.of(posting.description()));

        Optional<BaseCv> byTrack = profile.tracks().stream()
                .filter(Track::active)
                .filter(t -> profile.baseCv(t.baseCvId()).isPresent())
                .map(t -> new Scored(t, trackScore(t, title, all)))
                .filter(s -> s.score() > 0)
                .max(Comparator.comparingInt(Scored::score))
                .flatMap(s -> profile.baseCv(s.track().baseCvId()));
        if (byTrack.isPresent()) {
            return byTrack;
        }
        return profile.baseCvs().stream().max(Comparator.comparingDouble(atsScore));
    }

    static int trackScore(Track track, Set<String> titleTokens, Set<String> allTokens) {
        int score = 0;
        for (String role : track.roles()) {
            List<String> words = Tokens.of(role);
            if (!words.isEmpty() && titleTokens.containsAll(words)) {
                score += ROLE_WEIGHT;
            }
        }
        for (String keyword : track.keywords()) {
            List<String> words = Tokens.of(keyword);
            if (!words.isEmpty() && allTokens.containsAll(words)) {
                score += KEYWORD_WEIGHT;
            }
        }
        return score;
    }

    private record Scored(Track track, int score) {}
}
