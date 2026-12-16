package com.jobradar.application.application;

import java.net.URI;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Business tunables under {@code jobradar.applications}. Adapter settings (Google endpoints, SMTP,
 * downstream URLs) live with their adapters in {@code config}.
 *
 * @param defaultDailyCap    cap when the profile has none (docs: 10)
 * @param capZone            zone whose midnight resets the cap when the profile names none
 * @param followUpAfter      a follow-up becomes due this long after an application reached the employer
 * @param ghostAfter         from then on the user may mark it GHOSTED (suggested, never automatic)
 * @param interviewWindow    "interviews within N days of sending", the outcome metric
 * @param statsWeeks         weeks in the weekly series
 * @param bulkLimit          most ids one bulk approval takes
 * @param idempotencyTtl     how long an Idempotency-Key replays its first response
 * @param sendStuckAfter     an IN_FLIGHT send older than this is treated as UNCERTAIN (never resent)
 * @param oauthStateTtl      how long a Google consent may take before its state expires
 * @param gmailLinkedRedirect where the browser goes after the Google callback (the web app's settings page)
 */
@ConfigurationProperties("jobradar.applications")
public record ApplicationSettings(
        Integer defaultDailyCap,
        ZoneId capZone,
        Duration followUpAfter,
        Duration ghostAfter,
        Duration interviewWindow,
        Integer statsWeeks,
        Integer bulkLimit,
        Duration idempotencyTtl,
        Duration sendStuckAfter,
        Duration oauthStateTtl,
        URI gmailLinkedRedirect) {

    public ApplicationSettings {
        defaultDailyCap = defaultDailyCap == null ? 10 : defaultDailyCap;
        capZone = capZone == null ? ZoneId.of("Africa/Cairo") : capZone;
        followUpAfter = followUpAfter == null ? Duration.ofDays(7) : followUpAfter;
        ghostAfter = ghostAfter == null ? Duration.ofDays(21) : ghostAfter;
        interviewWindow = interviewWindow == null ? Duration.ofDays(21) : interviewWindow;
        statsWeeks = statsWeeks == null ? 8 : statsWeeks;
        bulkLimit = bulkLimit == null ? 50 : bulkLimit;
        idempotencyTtl = idempotencyTtl == null ? Duration.ofHours(24) : idempotencyTtl;
        sendStuckAfter = sendStuckAfter == null ? Duration.ofMinutes(10) : sendStuckAfter;
        oauthStateTtl = oauthStateTtl == null ? Duration.ofMinutes(10) : oauthStateTtl;
        gmailLinkedRedirect = gmailLinkedRedirect == null ? URI.create("http://localhost:5173/settings") : gmailLinkedRedirect;
    }

    public static ApplicationSettings defaults() {
        return new ApplicationSettings(null, null, null, null, null, null, null, null, null, null, null);
    }
}
