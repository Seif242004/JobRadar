package com.jobradar.application.domain;

import java.util.Map;
import java.util.Objects;

/**
 * One application email with the CV attached, ready for a sender.
 *
 * @param from        the user's address; null lets the provider fill it (Gmail uses the linked account)
 * @param headers     extra headers such as {@code X-JobRadar-Application-Id}, which lets the user (or a
 *                    later reconciliation) find exactly which message belongs to which application
 */
public record OutgoingEmail(String from, String to, String subject, String body, String attachmentName,
        byte[] attachment, Map<String, String> headers) {

    public OutgoingEmail {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(body, "body");
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public boolean hasAttachment() {
        return attachment != null && attachment.length > 0;
    }
}
