package com.jobradar.agent.application.agent;

import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.domain.chat.ToolCall;

/**
 * Live progress of a run, for the client: answer text as it streams, each tool call when the model makes
 * it, each result as soon as its tool finishes. Tool results arrive on worker threads, so implementations
 * must be thread-safe.
 */
public interface RunListener {

    RunListener NONE = new RunListener() {
        @Override
        public void token(String text) {}

        @Override
        public void toolCall(ToolCall call) {}

        @Override
        public void toolResult(ToolOutcome outcome) {}
    };

    void token(String text);

    void toolCall(ToolCall call);

    void toolResult(ToolOutcome outcome);
}
