package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.SourceView;
import com.jobradar.ingestion.domain.SourceHealth;
import com.jobradar.ingestion.domain.SourceRun;
import java.time.Instant;
import java.util.List;

/**
 * A source as {@code GET /sources} shows it. Its connector settings are left out: they can name
 * mailbox labels and are of no use to the dashboard. A tracked company's careers page and the
 * addresses it lists for applicants are shown, since the user gave that page. {@code offReason} says why
 * configuration switched a source off: {@code closed} (the company closed its board) or {@code moved}
 * (another source reads its new board).
 */
public record SourceResponse(
        String key,
        String type,
        boolean enabled,
        boolean configured,
        String schedule,
        int rateLimitPerMinute,
        Instant lastRunAt,
        Instant blockedUntil,
        SourceRunResponse lastRun,
        boolean paused,
        SourceHealth health,
        String companyName,
        boolean tracked,
        String careersPage,
        List<String> contactEmails,
        String offReason) {

    static SourceResponse of(SourceView view) {
        var s = view.source();
        SourceRun last = view.lastRun();
        return new SourceResponse(s.key(), s.type(), s.enabled(), view.configured(), s.schedule(), s.rateLimitPerMinute(),
                s.lastRunAt(), s.blockedUntil(), last == null ? null : SourceRunResponse.of(last), view.paused(), view.health(),
                s.config().string("companyName"), s.config().string("trackedBy") != null, s.config().string("careersPage"),
                s.config().strings("contactEmails"), s.config().string("offReason"));
    }
}
