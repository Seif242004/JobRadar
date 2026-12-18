package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.RawPosting;
import java.net.URI;
import java.util.List;
import java.util.Optional;

/** Turns a job URL the user pasted into a posting: through the ATS's API when it is a known ATS, else from the page. */
public interface PostingPageReader {

    /** @throws PageReadException when the page may not or cannot be read, or holds no posting */
    RawPosting read(URI url);

    /**
     * The ATS board behind a careers page, from the link itself or from the page's embeds and links.
     * Empty when the page names no ATS that JobRadar has a connector for.
     *
     * A reader that cannot look (a test double) finds none.
     *
     * @throws PageReadException when the page may not or cannot be read
     */
    default Optional<CareersBoard> findBoard(URI careersPage) {
        return Optional.empty();
    }

    /**
     * The board behind a careers page together with the contact addresses the page lists. A reader
     * that does not look at the page itself returns the board alone.
     *
     * @throws PageReadException when the page may not or cannot be read
     */
    default CareersPage inspectCareersPage(URI careersPage) {
        return new CareersPage(findBoard(careersPage), List.of());
    }

    /**
     * What a company's own site says about it. A reader that does not look at pages (a test
     * double) knows nothing beyond the link.
     *
     * @throws PageReadException when the page may not or cannot be read
     */
    default CompanySite readCompanySite(URI site) {
        return new CompanySite(site.toString(), null, null, List.of());
    }
}
