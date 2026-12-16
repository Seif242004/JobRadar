package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.ProfileDirectory;
import com.jobradar.application.application.view.StatsView;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.DailyCap;
import com.jobradar.application.domain.HistoryEntry;
import com.jobradar.application.domain.stats.ApplicationOutcome;
import com.jobradar.application.domain.stats.OutcomeCalculator;
import com.jobradar.application.domain.stats.OutcomeStats;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outcome analytics, computed from the {@code application_event} history on every request. A user has
 * at most a few hundred applications, so two indexed reads and an in-memory pass beat maintaining
 * counters that could drift from the history.
 */
@Service
@Transactional(readOnly = true)
public class StatsService {

    private static final Logger log = LoggerFactory.getLogger(StatsService.class);

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final ProfileDirectory profiles;
    private final ApplicationSettings settings;
    private final Clock clock;

    public StatsService(ApplicationRepository applications, HistoryRepository history, ProfileDirectory profiles,
            ApplicationSettings settings, Clock clock) {
        this.applications = applications;
        this.history = history;
        this.profiles = profiles;
        this.settings = settings;
        this.clock = clock;
    }

    public StatsView stats(UUID userId) {
        Instant now = clock.instant();
        DailyCap cap = cap(userId);
        Map<UUID, List<HistoryEntry>> byApplication = history.findByUserId(userId).stream()
                .collect(Collectors.groupingBy(HistoryEntry::applicationId));
        List<Application> all = applications.findAllByUserId(userId);
        List<ApplicationOutcome> outcomes = all.stream()
                .map(a -> ApplicationOutcome.of(a, byApplication.getOrDefault(a.id(), List.of())))
                .toList();
        OutcomeStats stats = OutcomeCalculator.compute(outcomes, now, cap.zone(), settings.statsWeeks(),
                settings.interviewWindow());
        long usedToday = applications.countEmailApprovalsSince(userId, cap.dayStart(now));
        return new StatsView(cap.limit(), usedToday, cap.nextReset(now), stats.weekly(), stats.responseRate(),
                stats.interviewsWithinWindow(), stats.byStatus(), stats.sent(), stats.responses(), stats.interviewRate(),
                stats.windowDays(), stats.bySource(), stats.byCvVersion());
    }

    /** Stats are read-only, so an unreachable profile-service degrades to the defaults instead of failing. */
    private DailyCap cap(UUID userId) {
        ApprovalContext context = new ApprovalContext(userId, profiles, settings);
        try {
            return context.cap();
        } catch (ApiException e) {
            log.warn("Profile unavailable for stats of user {}; showing the default cap", userId);
            return DailyCap.of(settings.defaultDailyCap(), settings.capZone());
        }
    }
}
