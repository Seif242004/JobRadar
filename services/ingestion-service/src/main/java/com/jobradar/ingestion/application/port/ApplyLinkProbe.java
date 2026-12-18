package com.jobradar.ingestion.application.port;

import java.net.URI;

/** Looks at a posting's apply page once and says whether the job is still taking applications. */
public interface ApplyLinkProbe {

    /** What one look at an apply page showed. */
    enum LinkState {
        /** The page answered and nothing on it says the job has closed. */
        OPEN,
        /** The page is gone (404 or 410), or says in plain words that the job is closed or expired. */
        GONE,
        /** Nothing can be said: not allowed to read it, blocked, rate-limited, a server error or a timeout. */
        UNKNOWN
    }

    LinkState check(URI applyUrl);
}
