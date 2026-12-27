package com.jobradar.matching.application;

import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.matching.application.port.MatchStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Tells each user, once, about a job they saved that closes within two days. Runs at startup on a background
 * thread: the refresh job starts every hour, which is often enough for a two-day warning, and nothing has to
 * keep a timer running. The mark on the match and the event are written together, so none is lost or doubled.
 */
@Component
@ConditionalOnProperty(name = "jobradar.matching.closing-reminder.enabled", havingValue = "true",
        matchIfMissing = true)
class SavedClosingReminder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SavedClosingReminder.class);
    static final Duration AHEAD = Duration.ofHours(48);

    private final MatchStore matches;
    private final ApplicationEventPublisher events;
    private final TransactionOperations transactions;
    private final Clock clock;

    SavedClosingReminder(MatchStore matches, ApplicationEventPublisher events, TransactionOperations transactions,
            Clock clock) {
        this.matches = matches;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("closing-reminder").start(this::runNow);
    }

    /** @return how many reminders were sent on */
    int runNow() {
        try {
            Integer sent = transactions.execute(status -> {
                Instant now = clock.instant();
                List<MatchStore.SavedClosing> closing = matches.claimSavedClosing(now, now.plus(AHEAD));
                closing.forEach(c ->
                        events.publishEvent(new SavedJobClosing(c.userId(), c.postingId(), c.deadline())));
                return closing.size();
            });
            if (sent != null && sent > 0) {
                log.info("{} saved jobs close within two days; their users are told", sent);
            }
            return sent == null ? 0 : sent;
        } catch (RuntimeException e) {
            // Not fatal: the next start picks the same ones up.
            log.warn("Closing reminders failed: {}", e.toString());
            return 0;
        }
    }
}
