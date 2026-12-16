package com.jobradar.profile.domain.cv;

import com.jobradar.profile.domain.BulletSection;

/** What a recognised CV heading starts: a bullet section, the languages list, or prose to skip. */
public sealed interface HeadingKind {

    record Section(BulletSection section) implements HeadingKind {}

    /** "Languages": its lines go to the header, not into bullets. */
    record Languages() implements HeadingKind {}

    /** Summary, interests, references: free prose that is not worth turning into bullets. */
    record Skip() implements HeadingKind {}
}
