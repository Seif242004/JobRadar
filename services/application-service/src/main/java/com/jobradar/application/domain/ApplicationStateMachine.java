package com.jobradar.application.domain;

import static com.jobradar.contracts.events.ApplicationStatus.APPLIED_MANUALLY;
import static com.jobradar.contracts.events.ApplicationStatus.APPROVED;
import static com.jobradar.contracts.events.ApplicationStatus.GHOSTED;
import static com.jobradar.contracts.events.ApplicationStatus.INTERVIEW;
import static com.jobradar.contracts.events.ApplicationStatus.OFFER;
import static com.jobradar.contracts.events.ApplicationStatus.PROPOSED;
import static com.jobradar.contracts.events.ApplicationStatus.REJECTED;
import static com.jobradar.contracts.events.ApplicationStatus.REPLIED;
import static com.jobradar.contracts.events.ApplicationStatus.SENT;
import static com.jobradar.contracts.events.ApplicationStatus.WITHDRAWN;

import com.jobradar.contracts.events.ApplicationStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The application lifecycle as a transition table (docs/v2/03-services.md):
 *
 * <pre>
 * PROPOSED ─► APPROVED ─► SENT ─► REPLIED | INTERVIEW | OFFER | REJECTED | GHOSTED
 *    │            │
 *    └────────────┴─► APPLIED_MANUALLY ─► (same outcomes as SENT)
 * INTERVIEW ─► OFFER | REJECTED          any non-final ─► WITHDRAWN
 * </pre>
 *
 * Two edges go beyond the brief because the product needs them: a manual application is tracked like
 * a sent one (it reached the employer, only not through us), and a reply or a late answer after
 * GHOSTED can still lead to an interview or a decision. OFFER, REJECTED and WITHDRAWN are final.
 *
 * <p>The table says what is possible; who may take an edge (only the system marks SENT, only the
 * approve endpoint approves) is decided by the use cases.
 */
public final class ApplicationStateMachine {

    private static final Set<ApplicationStatus> FINAL = EnumSet.of(OFFER, REJECTED, WITHDRAWN);
    private static final Set<ApplicationStatus> OUTCOMES = EnumSet.of(REPLIED, INTERVIEW, OFFER, REJECTED, GHOSTED);

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> NEXT = new EnumMap<>(ApplicationStatus.class);

    static {
        NEXT.put(PROPOSED, EnumSet.of(APPROVED, APPLIED_MANUALLY));
        NEXT.put(APPROVED, EnumSet.of(SENT, APPLIED_MANUALLY));
        NEXT.put(SENT, EnumSet.copyOf(OUTCOMES));
        NEXT.put(APPLIED_MANUALLY, EnumSet.copyOf(OUTCOMES));
        NEXT.put(REPLIED, EnumSet.of(INTERVIEW, OFFER, REJECTED));
        NEXT.put(GHOSTED, EnumSet.of(REPLIED, INTERVIEW, OFFER, REJECTED));
        NEXT.put(INTERVIEW, EnumSet.of(OFFER, REJECTED));
        for (ApplicationStatus status : ApplicationStatus.values()) {
            Set<ApplicationStatus> next = NEXT.computeIfAbsent(status, s -> EnumSet.noneOf(ApplicationStatus.class));
            if (!FINAL.contains(status)) {
                next.add(WITHDRAWN);
            }
        }
    }

    private ApplicationStateMachine() {
        throw new AssertionError();
    }

    /** Whether {@code from → to} is an edge of the lifecycle. A status never moves to itself. */
    public static boolean allows(ApplicationStatus from, ApplicationStatus to) {
        return NEXT.get(from).contains(to);
    }

    /** The statuses reachable in one step, for error messages and the UI. */
    public static Set<ApplicationStatus> next(ApplicationStatus from) {
        Set<ApplicationStatus> next = NEXT.get(from);
        return next.isEmpty() ? Set.of() : EnumSet.copyOf(next);
    }

    public static boolean isFinal(ApplicationStatus status) {
        return FINAL.contains(status);
    }

    /** An answer from the employer, good or bad (GHOSTED is the absence of one). */
    public static boolean isResponse(ApplicationStatus status) {
        return status == REPLIED || status == INTERVIEW || status == OFFER || status == REJECTED;
    }

    /** Waiting for the employer: the only statuses with a pending follow-up. */
    public static boolean awaitingReply(ApplicationStatus status) {
        return status == SENT || status == APPLIED_MANUALLY;
    }
}
