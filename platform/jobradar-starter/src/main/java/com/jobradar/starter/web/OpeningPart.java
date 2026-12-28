package com.jobradar.starter.web;

import java.util.Map;
import java.util.UUID;

/**
 * What one service adds to the single answer the web app opens with, in deploys where all services run in one
 * JVM (JobRadar lite). Opening the radar asks for the profile, the sources, the notifications, the matches and
 * their counts; as separate requests each of them crosses the gateway and a service of its own, and on a tenth
 * of a CPU that costs more than reading the data. Every part must be exactly what the service's own endpoint
 * answers, because the web app treats the two alike.
 */
public interface OpeningPart {

    /**
     * @param userId           the signed-in user
     * @param postedWithinDays the age limit the radar asks its matches with, or {@link #OWN_LIMIT}
     * @param seen             the tag of the matches this browser still has, or null
     */
    /** The browser does not know the person's age limit yet, on a first visit or after a new version. */
    int OWN_LIMIT = 0;

    record Request(UUID userId, int postedWithinDays, String seen) {}

    /** The name the web app asks for this part by. */
    String name();

    /** The part's fields in the answer. */
    Map<String, Object> read(Request request);
}
