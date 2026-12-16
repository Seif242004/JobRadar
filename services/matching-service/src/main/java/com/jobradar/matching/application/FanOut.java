package com.jobradar.matching.application;

import java.util.List;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;

/**
 * Runs one piece of work per item. A failure for one item (a bug, a bad row) is logged and the rest
 * go on, so one user cannot block a posting for everyone; a database failure is rethrown, because then
 * nothing can succeed and the Kafka error handler should retry the whole event.
 */
final class FanOut {

    private static final Logger log = LoggerFactory.getLogger(FanOut.class);

    private FanOut() {}

    static <T> int forEach(List<T> items, String what, Consumer<T> work) {
        int done = 0;
        for (T item : items) {
            try {
                work.accept(item);
                done++;
            } catch (DataAccessException e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Scoring {} {} failed; continuing with the others", what, item, e);
            }
        }
        return done;
    }
}
