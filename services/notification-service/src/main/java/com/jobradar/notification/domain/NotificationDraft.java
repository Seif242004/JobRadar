package com.jobradar.notification.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * A notification before routing: what to say and how to recognise a repeat.
 *
 * @param link      path inside the web app (starts with '/')
 * @param dedupeKey null for notifications that may repeat; otherwise unique per user
 */
public record NotificationDraft(
        NotificationKind kind, String title, String body, String link, UUID postingId, String dedupeKey) {

    /** Titles are shown as push headlines, which every channel truncates around this length. */
    public static final int MAX_TITLE = 120;

    public NotificationDraft {
        Objects.requireNonNull(kind, "kind");
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("a notification needs a title");
        }
        title = title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE - 1) + "…" : title;
        if (link != null && !link.startsWith("/")) {
            throw new IllegalArgumentException("a link is a path inside the web app");
        }
    }
}
