package com.jobradar.ingestion.application;

import java.util.UUID;

/**
 * What happened to one incoming posting.
 *
 * @param postingId the catalog posting it now is (for a duplicate: the canonical posting)
 */
public record IngestOutcome(Kind kind, UUID postingId) {

    public enum Kind {
        /** New in the catalog; {@code posting.ingested} published. */
        CREATED,
        /** Known from this source and materially changed; {@code posting.updated} published. */
        UPDATED,
        /** Known from this source, nothing material changed. */
        UNCHANGED,
        /** The same job as a posting from another source; merged into it. */
        DUPLICATE
    }
}
