package com.jobradar.starter.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Cursor pagination response: {@code {"items": [...], "nextCursor": "..."}}. Cursors are opaque to the
 * client; services encode their sort key and the row ID so concurrent inserts never shift a page.
 */
public record CursorPage<T>(List<T> items, String nextCursor) {

    public static <T> CursorPage<T> of(List<T> items, String nextCursor) {
        return new CursorPage<>(List.copyOf(items), nextCursor);
    }

    public static String encode(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String cursor) {
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
        }
    }

    /** Clamps a requested page size to [1, 100], defaulting to 20. */
    public static int limit(Integer requested) {
        if (requested == null) {
            return 20;
        }
        return Math.max(1, Math.min(100, requested));
    }
}
