package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.CompanySite;
import com.jobradar.ingestion.application.port.PostingPageReader;
import org.springframework.stereotype.Service;

/**
 * Looks at a company's own website before the user writes to it, so a cold e-mail can say what the
 * company does in its own words and go to the address it publishes. Nothing is stored.
 */
@Service
public class CompanySiteService {

    private final PostingPageReader pages;

    public CompanySiteService(PostingPageReader pages) {
        this.pages = pages;
    }

    /** @throws com.jobradar.ingestion.application.port.PageReadException when the site may not or cannot be read */
    public CompanySite read(String url) {
        return pages.readCompanySite(CompanyTrackingService.parse(url));
    }
}
