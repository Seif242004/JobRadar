package com.jobradar.application.application.view;

import com.jobradar.application.domain.stats.Breakdown;
import com.jobradar.application.domain.stats.WeekBucket;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /applications/stats}. The first fields are what the web app reads today; the rest are the
 * outcome analytics (docs/v2/03-services.md).
 *
 * @param approvedToday           approvals that send counted against today's cap
 * @param interviewsWithin21Days  applications that reached an interview within {@code interviewWindowDays}
 *                                of being sent (the field name is the UI's; the window is configurable)
 */
public record StatsView(int dailyCap, long approvedToday, Instant capResetsAt, List<WeekBucket> weekly,
        double responseRate, long interviewsWithin21Days, Map<ApplicationStatus, Long> byStatus, long sent,
        long responses, double interviewRate, int interviewWindowDays, List<Breakdown> bySource,
        List<Breakdown> byCvVersion) {}
