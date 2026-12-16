package com.jobradar.ingestion.domain;

/**
 * Identity of postings a user adds by hand that do not belong to a known ATS. The external ID is a
 * hash of the canonical URL or text, so pasting the same thing twice lands on the same posting.
 */
public final class ManualSource {

    public static final String SOURCE = "manual";
    private static final int ID_HEX_CHARS = 32;

    private ManualSource() {}

    public static String urlId(String url) {
        String canonical = PostingNormalizer.applyUrl(url);
        return "url:" + PostingNormalizer.sha256(canonical == null ? url.strip() : canonical).substring(0, ID_HEX_CHARS);
    }

    public static String textId(String text) {
        return "text:" + PostingNormalizer.sha256(PostingNormalizer.canonicalText(text)).substring(0, ID_HEX_CHARS);
    }
}
