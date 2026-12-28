package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.domain.Application;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Announces each planned interview once, the day before, so there is an evening left to prepare. */
@Service
public class InterviewReminder {

    static final Duration AHEAD = Duration.ofHours(24);
    /** Someone who sets a time this close has it on their mind already. */
    static final Duration JUST_SET = Duration.ofHours(12);
    private static final int BATCH = 100;

    private final ApplicationRepository applications;
    private final ApplicationEvents events;
    private final Clock clock;

    public InterviewReminder(ApplicationRepository applications, ApplicationEvents events, Clock clock) {
        this.applications = applications;
        this.events = events;
        this.clock = clock;
    }

    /** @return how many interviews were announced */
    @Transactional
    public int announceDue() {
        Instant now = clock.instant();
        List<Application> soon = applications.findInterviewsToRemind(now, now.plus(AHEAD), BATCH);
        for (Application application : soon) {
            application.interviewReminded();
            applications.save(application);
            events.interviewSoon(application);
        }
        return soon.size();
    }
}
