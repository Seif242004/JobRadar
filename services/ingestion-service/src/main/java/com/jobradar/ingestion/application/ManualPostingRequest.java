package com.jobradar.ingestion.application;

/**
 * A posting the user adds by hand: either a link ({@code url}) or pasted text with optional hints.
 */
public record ManualPostingRequest(String url, String text, String companyName, String title, String applyUrl) {

    public boolean byUrl() {
        return url != null && !url.isBlank();
    }

    /** Stable fingerprint of the request body, to reject an {@code Idempotency-Key} reused for something else. */
    String fingerprint() {
        return String.join("\u0000", nz(url), nz(text), nz(companyName), nz(title), nz(applyUrl));
    }

    private static String nz(String value) {
        return value == null ? "" : value.strip();
    }
}
