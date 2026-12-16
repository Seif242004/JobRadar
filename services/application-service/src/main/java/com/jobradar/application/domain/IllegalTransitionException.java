package com.jobradar.application.domain;

import com.jobradar.contracts.events.ApplicationStatus;

/** A transition that is not an edge of {@link ApplicationStateMachine}. */
public class IllegalTransitionException extends RuntimeException {

    private final ApplicationStatus from;
    private final ApplicationStatus to;

    public IllegalTransitionException(ApplicationStatus from, ApplicationStatus to) {
        super("an application in " + from + " cannot move to " + to
                + (ApplicationStateMachine.next(from).isEmpty() ? " (it is final)"
                        : "; allowed: " + ApplicationStateMachine.next(from)));
        this.from = from;
        this.to = to;
    }

    public ApplicationStatus from() {
        return from;
    }

    public ApplicationStatus to() {
        return to;
    }
}
