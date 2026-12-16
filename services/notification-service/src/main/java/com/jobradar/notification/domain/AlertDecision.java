package com.jobradar.notification.domain;

import java.time.Instant;

/** The outcome of {@link MatchAlertPolicy}. */
public sealed interface AlertDecision {

    /** Strong, fresh and the tailored CV is ready. */
    record ApplyNow() implements AlertDecision {}

    /** Hot, but no apply-now is possible (weaker fit, too old, or the CV did not come in time). */
    record HotPush() implements AlertDecision {}

    /** Warm: collect it for the next three-hourly batch. */
    record Batch() implements AlertDecision {}

    /** Could become an apply-now once the CV arrives; look again at {@code until}. */
    record WaitForCv(Instant until) implements AlertDecision {}

    /** Nothing to send (ineligible, backlog, already pushed, or the match is not in yet). */
    record Nothing() implements AlertDecision {}

    AlertDecision APPLY_NOW = new ApplyNow();
    AlertDecision HOT_PUSH = new HotPush();
    AlertDecision BATCH = new Batch();
    AlertDecision NOTHING = new Nothing();
}
