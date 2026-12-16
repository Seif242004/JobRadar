package com.jobradar.notification.infra.kafka;

import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import com.jobradar.contracts.DomainEvent;
import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.Topics;
import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.notification.application.ApplicationActivityService;
import com.jobradar.notification.application.MatchAlertService;
import com.jobradar.notification.application.UserLifecycleService;
import com.jobradar.starter.events.EventEnvelopeReader;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Feeds the listener real wire JSON, as it arrives from Kafka, and checks where each event goes. */
class NotificationEventsListenerTest {

    final JsonMapper json = JsonMapper.builder().build();
    final UserLifecycleService users = mock(UserLifecycleService.class);
    final MatchAlertService matches = mock(MatchAlertService.class);
    final ApplicationActivityService applications = mock(ApplicationActivityService.class);
    final NotificationEventsListener listener =
            new NotificationEventsListener(new EventEnvelopeReader(json), users, matches, applications);
    final UUID user = UUID.randomUUID();
    final UUID posting = UUID.randomUUID();
    final UUID application = UUID.randomUUID();

    @Test
    void userEvents() {
        UserRegistered registered = new UserRegistered(user, "sara@example.com", "Sara");
        EventEnvelope<UserRegistered> r = EventEnvelope.of(registered, "identity-service");
        EventEnvelope<UserDeleted> d = EventEnvelope.of(new UserDeleted(user), "identity-service");

        listener.onUserEvent(record(Topics.USER, r));
        listener.onUserEvent(record(Topics.USER, d));

        then(users).should().onRegistered(r.eventId(), registered);
        then(users).should().onDeleted(d.eventId(), new UserDeleted(user));
    }

    @Test
    void matchAndCvEvents() {
        MatchScored scored = new MatchScored(user, posting, true, 91.0, 0.8, Band.HOT, 0.9, "strong", 12);
        CvTailored tailored = new CvTailored(user, posting, UUID.randomUUID(), 88.0, "cv/1.pdf");
        EventEnvelope<MatchScored> m = EventEnvelope.of(scored, "matching-service");
        EventEnvelope<CvTailored> c = EventEnvelope.of(tailored, "cv-service");

        listener.onMatchEvent(record(Topics.MATCH, m));
        listener.onMatchEvent(record(Topics.CV, c));

        then(matches).should().onMatchScored(m.eventId(), m.occurredAt(), scored);
        then(matches).should().onCvTailored(c.eventId(), tailored);
    }

    @Test
    void applicationEvents() {
        ApplicationProposed proposed = new ApplicationProposed(user, application, posting, ApplyChannel.EMAIL);
        ApplicationApproved approved = new ApplicationApproved(user, application, posting);
        ApplicationSent sent = new ApplicationSent(user, application, posting, Instant.parse("2026-12-16T09:00:00Z"));
        ApplicationStatusChanged changed =
                new ApplicationStatusChanged(user, application, posting, ApplicationStatus.SENT, ApplicationStatus.INTERVIEW);
        EventEnvelope<ApplicationProposed> p = EventEnvelope.of(proposed, "application-service");
        EventEnvelope<ApplicationApproved> a = EventEnvelope.of(approved, "application-service");
        EventEnvelope<ApplicationSent> s = EventEnvelope.of(sent, "application-service");
        EventEnvelope<ApplicationStatusChanged> st = EventEnvelope.of(changed, "application-service");

        for (EventEnvelope<? extends DomainEvent> e : java.util.List.of(p, a, s, st)) {
            listener.onApplicationEvent(record(Topics.APPLICATION, e));
        }

        then(applications).should().onProposed(p.eventId(), proposed);
        then(applications).should().onApproved(a.eventId(), approved);
        then(applications).should().onSent(s.eventId(), sent);
        then(applications).should().onStatusChanged(st.eventId(), st.occurredAt(), changed);
    }

    @Test
    void unknownTypesFromNewerProducersAreSkipped() {
        listener.onApplicationEvent(new ConsumerRecord<>(Topics.APPLICATION, 0, 0L, user.toString(), """
                {"eventId":"%s","type":"application.archived","version":1,"occurredAt":"2026-12-16T10:00:00Z",
                 "source":"application-service","data":{"userId":"%s"}}
                """.formatted(UUID.randomUUID(), user)));

        then(applications).shouldHaveNoInteractions();
    }

    private ConsumerRecord<String, String> record(String topic, EventEnvelope<?> envelope) {
        return new ConsumerRecord<>(topic, 0, 0L, user.toString(), json.writeValueAsString(envelope));
    }
}
