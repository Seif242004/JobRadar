package com.jobradar.identity.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the admin's pages show about the people using JobRadar. */
public final class People {

    private People() {}

    /**
     * @param lastSeenAt the last time a device of theirs signed in or renewed its session (about every
     *                   15 minutes of use); null when that was longer ago than sessions are kept
     */
    public record Person(UUID id, String email, String displayName, boolean admin, Instant createdAt,
            Instant lastSeenAt) {}

    public record Counts(long people, long seenThisWeek, long joinedThisWeek, long openInvites) {}

    /**
     * @param databaseLimitBytes what the hosting plan allows, for the "how full" bar
     * @param serverStartedAt    when this server started, which tells an admin whether a deploy went through
     */
    public record Overview(long people, long seenThisWeek, long joinedThisWeek, long openInvites, long databaseBytes,
            long databaseLimitBytes, Instant serverStartedAt) {}

    public record Page(List<Person> items, long total) {}
}
