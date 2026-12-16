package com.jobradar.ingestion.application.port;

import java.time.Duration;

/**
 * A public site refused us: HTTP 403 or 503, or a page that asks the visitor to prove they are
 * human. Handled like a 429: the source is paused for {@link #retryAfter()} and is never retried
 * early, through another route, or with anything that hides who we are.
 */
public class SourceBlockedException extends SourceRateLimitedException {

    /** How long a blocked public site is left alone. */
    public static final Duration BACK_OFF = Duration.ofHours(12);

    public SourceBlockedException(String source, String why) {
        super(source + " refused automated reading (" + why + "); paused, not worked around", BACK_OFF, true);
    }
}
