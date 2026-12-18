package com.jobradar.ingestion.application.port;

import java.util.List;

/**
 * What a company's own website says about it, for a cold e-mail: its name, the line it describes
 * itself with, and the addresses it publishes for applicants. Every field may be missing.
 *
 * @param url           the page that was read
 * @param name          the company's name as the site gives it, or null
 * @param description   the site's own one-line description of the company, or null
 * @param contactEmails addresses the page publishes, recruiting ones first
 */
public record CompanySite(String url, String name, String description, List<String> contactEmails) {

    public CompanySite {
        contactEmails = contactEmails == null ? List.of() : List.copyOf(contactEmails);
    }
}
