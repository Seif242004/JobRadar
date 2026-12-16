package com.jobradar.application.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/** Reads the recipient out of a posting's apply email or a {@code mailto:} link (ported from v1). */
public final class MailTarget {

    // Deliberately strict: one plain address, no display name, no list, no control characters, so a
    // posting can never smuggle extra recipients or headers into the message.
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9._%+'-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+");

    private MailTarget() {}

    /** Accepts {@code hr@example.com} and {@code mailto:hr@example.com?subject=...}. */
    public static Optional<String> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String address = value.strip();
        if (address.regionMatches(true, 0, "mailto:", 0, 7)) {
            address = address.substring(7);
            int query = address.indexOf('?');
            if (query >= 0) {
                address = address.substring(0, query);
            }
        }
        return ADDRESS.matcher(address).matches() ? Optional.of(address) : Optional.empty();
    }
}
