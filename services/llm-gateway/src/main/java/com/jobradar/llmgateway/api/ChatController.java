package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.ChatResult;
import com.jobradar.llmgateway.application.ChatService;
import com.jobradar.llmgateway.application.ChatStreamListener;
import com.jobradar.llmgateway.domain.ToolCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Chat completions, blocking or streamed as Server-Sent Events. Service tokens only (scope internal). */
@RestController
@RequestMapping("/v1/chat")
@Tag(name = "chat")
class ChatController {

    private static final Duration STREAM_TIMEOUT = Duration.ofMinutes(5);

    private final ChatService chat;
    private final ExecutorService streamExecutor;

    public ChatController(ChatService chat, @Qualifier("llmStreamExecutor") ExecutorService streamExecutor) {
        this.chat = chat;
        this.streamExecutor = streamExecutor;
    }

    @PostMapping
    @Operation(summary = "Chat completion routed by task profile, with fallback, budgets and caching")
    public ChatResult chat(@Valid @RequestBody ChatRequestBody body) {
        return chat.chat(body.toCommand());
    }

    /**
     * Events: {@code token} {"text"}, {@code tool_call} {"id","name","arguments"}, then {@code done} (the full
     * response, as {@code POST /v1/chat} returns it) or {@code error} (a problem detail).
     */
    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Streamed chat completion (Server-Sent Events)")
    public SseEmitter stream(@Valid @RequestBody ChatRequestBody body) {
        var command = body.toCommand();
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT.toMillis());
        streamExecutor.execute(() -> chat.stream(command, new EmitterListener(emitter)));
        return emitter;
    }

    /** Writes stream events to the emitter; a failed write means the client left, which stops the stream. */
    private record EmitterListener(SseEmitter emitter) implements ChatStreamListener {

        @Override
        public void token(String text) {
            send("token", Map.of("text", text));
        }

        @Override
        public void toolCall(ToolCall call) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", call.id());
            data.put("name", call.name());
            data.put("arguments", call.arguments());
            send("tool_call", data);
        }

        @Override
        public void done(ChatResult result) {
            send("done", result);
            emitter.complete();
        }

        @Override
        public void error(RuntimeException error) {
            try {
                send("error", Problems.of(error));
                emitter.complete();
            } catch (ClientGoneException gone) {
                emitter.completeWithError(gone);
            }
        }

        private void send(String name, Object data) {
            try {
                emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                throw new ClientGoneException(e);
            }
        }
    }
}
