package com.jobradar.application.domain.stats;

import com.jobradar.contracts.events.ApplicationStatus;
import java.util.List;
import java.util.Map;

/**
 * @param interviewsWithinWindow applications that reached an interview within {@code windowDays} of
 *                               being sent: the outcome metric JobRadar optimises for
 */
public record OutcomeStats(Map<ApplicationStatus, Long> byStatus, List<WeekBucket> weekly, long sent, long responses,
        double responseRate, long interviewsWithinWindow, double interviewRate, int windowDays,
        List<Breakdown> bySource, List<Breakdown> byCvVersion) {}
