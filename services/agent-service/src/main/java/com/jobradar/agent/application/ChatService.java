package com.jobradar.agent.application;

import com.jobradar.agent.application.agent.AgentLoop;
import com.jobradar.agent.application.agent.RunInput;
import com.jobradar.agent.application.agent.RunJournal;
import com.jobradar.agent.application.agent.RunListener;
import com.jobradar.agent.application.agent.RunOutcome;
import com.jobradar.agent.application.port.AgentRunRepository;
import com.jobradar.agent.application.port.AgentStepRepository;
import com.jobradar.agent.application.port.Cancellation;
import com.jobradar.agent.application.port.ConversationRepository;
import com.jobradar.agent.application.port.MessageRepository;
import com.jobradar.agent.application.prompt.SystemPrompts;
import com.jobradar.agent.application.tool.ToolOutcome;
import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.AgentStep;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.RunStatus;
import com.jobradar.agent.domain.RunTotals;
import com.jobradar.agent.domain.StepKind;
import com.jobradar.agent.domain.StoredToolCall;
import com.jobradar.agent.domain.StoredToolResult;
import com.jobradar.agent.application.tools.StandardTools;
import java.util.Set;
import java.util.stream.Collectors;
import com.jobradar.agent.domain.chat.ChatMessage;
import com.jobradar.agent.domain.chat.ToolCall;
import com.jobradar.contracts.UuidV7;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * One chat turn, in two phases. {@link #start} runs in a transaction while the HTTP request is still a
 * normal request, so ownership, the hourly limit and "one run at a time" fail as ordinary problem
 * responses. {@link #run} then drives the agent loop while the response streams; it holds no
 * transaction, and each step and message is written as it happens.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    /** A started turn: the stored user message and its run, plus the history the model will see. */
    public record Turn(UUID userId, UUID conversationId, UUID runId, ConversationMode mode, String content,
            UUID postingId, List<ChatMessage> history) {}

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final AgentRunRepository runs;
    private final AgentStepRepository steps;
    private final AgentLoop loop;
    private final SystemPrompts prompts;
    private final AgentSettings settings;
    private final Clock clock;

    public ChatService(ConversationRepository conversations, MessageRepository messages, AgentRunRepository runs,
            AgentStepRepository steps, AgentLoop loop, SystemPrompts prompts, AgentSettings settings, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.runs = runs;
        this.steps = steps;
        this.loop = loop;
        this.prompts = prompts;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional
    public Turn start(UUID userId, UUID conversationId, String content, UUID postingId) {
        Instant now = clock.instant();
        Conversation conversation = conversations.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> ApiException.notFound("Conversation", conversationId));
        long recent = messages.countUserMessagesSince(userId, now.minus(Duration.ofHours(1)));
        if (recent >= settings.messagesPerHour()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "rate-limited", "Too many messages",
                    "You can send " + settings.messagesPerHour() + " messages an hour to the copilot; try again later.");
        }
        if (runs.findRunning(conversationId).stream().anyMatch(r -> r.activeAt(now))) {
            throw ApiException.conflict("run-in-progress", "The copilot is still answering",
                    "Wait for the current answer to finish, or stop it, before sending another message.");
        }
        List<ChatMessage> history = messages.findByConversation(conversationId).stream()
                .map(ChatService::toChat)
                .toList();
        AgentRun run = runs.save(AgentRun.start(UuidV7.next(), conversationId, userId,
                SystemPrompts.versionFor(conversation.mode()), now));
        messages.save(Message.user(UuidV7.next(), conversationId, run.id(), content.strip(), now));
        conversation.onUserMessage(content, now);
        conversations.save(conversation);
        return new Turn(userId, conversationId, run.id(), conversation.mode(), content.strip(), postingId, history);
    }

    /** Runs the loop for a started turn and closes its run; never throws for a model or tool failure. */
    public RunOutcome run(Turn turn, RunListener listener, Cancellation cancellation) {
        Journal journal = new Journal(turn);
        RunOutcome outcome;
        try {
            SystemPrompts.Rendered prompt = prompts.render(turn.mode(), turn.postingId());
            outcome = loop.run(new RunInput(turn.userId(), turn.conversationId(), turn.runId(), turn.mode(),
                    prompt.text(), prompt.cvShared() ? turn.history() : withoutCv(turn.history()), turn.content(),
                    cancellation), listener, journal);
        } catch (RuntimeException e) {
            log.error("Agent run {} failed", turn.runId(), e);
            outcome = RunOutcome.failed(RunTotals.ZERO, "The copilot hit an internal error.", "agent-error");
        }
        finish(turn, outcome);
        return outcome;
    }

    private void finish(Turn turn, RunOutcome outcome) {
        Instant now = clock.instant();
        runs.findById(turn.runId()).ifPresent(run -> {
            if (run.status() == RunStatus.RUNNING) {
                run.finish(outcome.totals(), outcome.status(), outcome.error(), now);
                runs.save(run);
            }
        });
        conversations.findByIdAndUserId(turn.conversationId(), turn.userId()).ifPresent(c -> {
            c.touch(now);
            conversations.save(c);
        });
        log.info("Agent run {} ended {} after {} steps, {} tokens, ${}", turn.runId(), outcome.status(),
                outcome.totals().steps(), outcome.totals().tokens(), outcome.totals().costUsd());
    }

    /** An earlier answer of a tool may hold the CV; it is not sent again once the user has taken their word back. */
    static List<ChatMessage> withoutCv(List<ChatMessage> history) {
        Set<String> cvCalls = history.stream().flatMap(m -> m.toolCalls().stream())
                .filter(c -> StandardTools.SHOW_THE_CV.contains(c.name())).map(ToolCall::id).collect(Collectors.toSet());
        return history.stream().map(m -> m.toolCallId() != null && cvCalls.contains(m.toolCallId())
                ? ChatMessage.tool(m.toolCallId(), "(Left out: the user no longer shares their CV with the AI.)") : m).toList();
    }

    static ChatMessage toChat(Message m) {
        return switch (m.role()) {
            case USER -> ChatMessage.user(m.content());
            case ASSISTANT -> ChatMessage.assistant(m.content(),
                    m.toolCalls().stream().map(c -> new ToolCall(c.id(), c.name(), c.arguments())).toList());
            case TOOL -> ChatMessage.tool(m.toolCallId(), m.content());
        };
    }

    /** Writes the run's steps and messages as the loop produces them. */
    private final class Journal implements RunJournal {

        private final Turn turn;
        private final AtomicInteger nextIdx = new AtomicInteger();

        private Journal(Turn turn) {
            this.turn = turn;
        }

        @Override
        public void step(StepKind kind, String name, JsonNode input, JsonNode output, long latencyMs, String error) {
            steps.save(AgentStep.of(UuidV7.next(), turn.runId(), nextIdx.getAndIncrement(), kind, name,
                    input, output, latencyMs, error, clock.instant()));
        }

        @Override
        public UUID assistant(String content, List<ToolCall> calls) {
            List<StoredToolCall> stored = calls.stream()
                    .map(c -> new StoredToolCall(c.id(), c.name(), c.arguments()))
                    .toList();
            return messages.save(Message.assistant(UuidV7.next(), turn.conversationId(), turn.runId(), content,
                    stored, clock.instant())).id();
        }

        @Override
        public void tool(ToolOutcome outcome, String modelContent) {
            messages.save(Message.tool(UuidV7.next(), turn.conversationId(), turn.runId(), outcome.call().id(),
                    outcome.call().name(), modelContent, new StoredToolResult(outcome.result().ok(),
                            outcome.result().summary(), outcome.result().data()), clock.instant()));
        }
    }
}
