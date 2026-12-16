package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.ToolCall;

/**
 * Receives a streamed answer. Exactly one of {@link #done} or {@link #error} is called last. A listener
 * that can no longer deliver (the client went away) throws {@link ClientGoneException} to stop the stream.
 */
public interface ChatStreamListener {

    void token(String text);

    void toolCall(ToolCall call);

    void done(ChatResult result);

    void error(RuntimeException error);

    /** Thrown by a listener when the client disconnected; the provider connection is then closed. */
    class ClientGoneException extends RuntimeException {
        public ClientGoneException(Throwable cause) {
            super("client disconnected", cause);
        }
    }
}
