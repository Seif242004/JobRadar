package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.InterviewSoon;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InterviewReminderTest {

    final World world = new World();

    private UUID interviewAt(Instant at) {
        UUID id = world.propose(world.webPosting("Java Developer"));
        world.statuses.change(USER, id, ApplicationStatus.APPLIED_MANUALLY, null);
        world.statuses.change(USER, id, ApplicationStatus.INTERVIEW, null);
        world.statuses.planInterview(USER, id, at);
        return id;
    }

    @Test
    void isAnnouncedOnceTheDayBefore() {
        Instant at = World.NOW.plus(Duration.ofDays(3));
        UUID id = interviewAt(at);
        world.maintenance.run();
        assertThat(world.events(InterviewSoon.class)).isEmpty();

        world.clock.advance(Duration.ofDays(2).plusMinutes(1));
        world.maintenance.run();
        world.maintenance.run();
        assertThat(world.events(InterviewSoon.class)).singleElement()
                .satisfies(e -> assertThat(e.applicationId()).isEqualTo(id))
                .satisfies(e -> assertThat(e.interviewAt()).isEqualTo(at));
    }

    @Test
    void isAnnouncedAgainWhenItMovesToAnotherDay() {
        UUID id = interviewAt(World.NOW.plus(Duration.ofHours(20)));
        world.maintenance.run();
        world.statuses.planInterview(USER, id, World.NOW.plus(Duration.ofHours(44)));
        world.maintenance.run();
        assertThat(world.events(InterviewSoon.class)).hasSize(1);

        world.clock.advance(Duration.ofHours(21));
        world.maintenance.run();
        assertThat(world.events(InterviewSoon.class)).hasSize(2);
    }

    @Test
    void staysQuietForOneThatWasOnlyJustSetOrIsNoLongerOn() {
        interviewAt(World.NOW.plus(Duration.ofHours(2)));
        UUID off = interviewAt(World.NOW.plus(Duration.ofHours(20)));
        world.statuses.planInterview(USER, off, null);
        UUID rejected = interviewAt(World.NOW.plus(Duration.ofHours(20)));
        world.statuses.change(USER, rejected, ApplicationStatus.REJECTED, null);

        world.maintenance.run();
        assertThat(world.events(InterviewSoon.class)).isEmpty();
    }
}
