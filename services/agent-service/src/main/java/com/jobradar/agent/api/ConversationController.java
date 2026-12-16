package com.jobradar.agent.api;

import com.jobradar.agent.application.AgentSettings;
import com.jobradar.agent.application.ChatService;
import com.jobradar.agent.application.ConversationService;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.view.ConversationDetailView;
import com.jobradar.agent.application.view.ConversationView;
import com.jobradar.agent.application.view.RunView;
import com.jobradar.agent.config.AgentConfiguration;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The copilot's conversations; reached as {@code /api/agent/**} through the gateway. */
@RestController
@RequestMapping("/conversations")
@Tag(name = "conversations")
class ConversationController {

    private final ConversationService conversations;
    private final ChatService chat;
    private final ExecutorService executor;
    private final AgentSettings settings;

    ConversationController(ConversationService conversations, ChatService chat,
            @Qualifier(AgentConfiguration.AGENT_EXECUTOR) ExecutorService executor, AgentSettings settings) {
        this.conversations = conversations;
        this.chat = chat;
        this.executor = executor;
        this.settings = settings;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Start a conversation (mode GENERAL or CV_BUILDER)")
    ConversationView create(CurrentUser user, @Valid @RequestBody(required = false) CreateConversationRequest request) {
        CreateConversationRequest body = request == null ? new CreateConversationRequest(null, null) : request;
        return conversations.create(user.id(), body.title(), body.mode());
    }

    @GetMapping
    @Operation(summary = "My conversations, most recently active first")
    CursorPage<ConversationView> list(CurrentUser user, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return conversations.list(user.id(), cursor, limit);
    }

    @GetMapping("/{id}")
    @Operation(summary = "A conversation with its messages and tool results")
    ConversationDetailView get(CurrentUser user, @PathVariable UUID id) {
        return conversations.get(user.id(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a conversation and its run traces")
    void delete(CurrentUser user, @PathVariable UUID id) {
        conversations.delete(user.id(), id);
    }

    /**
     * Sends a message and streams the answer as Server-Sent Events. The turn is checked and stored before
     * the stream opens, so an unknown conversation, the hourly limit or a run in progress are ordinary
     * problem responses; closing the connection cancels the run.
     */
    @PostMapping(path = "/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Send a message; the answer streams as token, tool_call, tool_result, done or error events")
    SseEmitter send(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody SendMessageRequest request) {
        ChatService.Turn turn = chat.start(user.id(), id, request.content(), request.postingId());
        SseEmitter emitter = new SseEmitter(settings.streamTimeout().toMillis());
        Cancellation cancellation = new Cancellation();
        emitter.onCompletion(cancellation::cancel);
        emitter.onTimeout(cancellation::cancel);
        emitter.onError(e -> cancellation.cancel());
        SseRunStream stream = new SseRunStream(emitter, cancellation);
        // The executor carries this request's security context, so tools call other services as this user.
        executor.execute(() -> {
            RunOutcome outcome = chat.run(turn, stream, cancellation);
            stream.finish(turn.runId(), outcome);
        });
        return emitter;
    }

    @GetMapping("/{id}/runs/{runId}")
    @Operation(summary = "One run's trace: prompt version, model, tokens, cost and every step")
    RunView run(CurrentUser user, @PathVariable UUID id, @PathVariable UUID runId) {
        return conversations.run(user.id(), id, runId);
    }
}
