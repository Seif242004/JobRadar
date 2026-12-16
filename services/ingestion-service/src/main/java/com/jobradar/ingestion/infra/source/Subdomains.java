package com.jobradar.ingestion.infra.source;

import com.jobradar.ingestion.application.port.SourceFetchException;
import java.util.regex.Pattern;

/** Board tokens that become part of a host name, so they must be a single DNS label. */
final class Subdomains {

    private static final Pattern LABEL = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");

    private Subdomains() {}

    static String require(String token) {
        String lower = token == null ? "" : token.strip().toLowerCase(java.util.Locale.ROOT);
        if (!LABEL.matcher(lower).matches()) {
            throw new SourceFetchException("board token '" + token + "' is not a valid subdomain");
        }
        return lower;
    }
}
