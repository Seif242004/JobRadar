package com.jobradar.agent.application.port;

/** The run was cancelled (the client disconnected or pressed stop) while this work was in progress. */
public class RunCancelledException extends RuntimeException {

    public RunCancelledException() {
        super("the run was cancelled", null, false, false);
    }
}
