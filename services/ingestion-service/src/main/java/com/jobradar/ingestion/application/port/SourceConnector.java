package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.List;

/**
 * Reads the postings currently visible in one kind of source. One instance serves every configured
 * source of its {@link #type()}: the source's own settings (board token, search location) come with
 * each call.
 *
 * <p>Guardrails every implementation keeps: only public, documented endpoints or the user's own
 * mailbox; never a login to a third-party site; never LinkedIn pages; public pages only where robots.txt allows
 * them; an HTTP 429, a block or a human check is surfaced as {@link SourceRateLimitedException} and
 * never retried early or worked around.
 */
public interface SourceConnector {

    /** Connector type, matched against {@code source.type}; also stored as {@code posting.source}. */
    String type();

    /**
     * True when one successful fetch lists every open job of the source (a company's ATS board), so a
     * posting missing from consecutive runs can be closed. Search feeds and mailboxes only show a
     * window and return false.
     */
    default boolean completeListing() {
        return false;
    }

    /** False when a credential the connector needs is not configured; the scheduler then skips it quietly. */
    default boolean configured() {
        return true;
    }

    /**
     * @throws SourceRateLimitedException when the source asks us to back off
     * @throws SourceFetchException       when the source cannot be read
     */
    List<RawPosting> fetch(SourceDefinition source);
}
