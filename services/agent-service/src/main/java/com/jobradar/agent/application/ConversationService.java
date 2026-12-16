package com.jobradar.agent.application;

import com.jobradar.agent.application.port.AgentRunRepository;
import com.jobradar.agent.application.port.AgentStepRepository;
import com.jobradar.agent.application.port.ConversationRepository;
import com.jobradar.agent.application.port.MessageRepository;
import com.jobradar.agent.application.tool.ToolRegistry;
import com.jobradar.agent.application.view.ConversationDetailView;
import com.jobradar.agent.application.view.ConversationView;
import com.jobradar.agent.application.view.MessageView;
import com.jobradar.agent.application.view.MessageView.ToolCallView;
import com.jobradar.agent.application.view.MessageView.ToolResultView;
import com.jobradar.agent.application.view.RunView;
import com.jobradar.agent.application.view.ToolView;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.MessageRole;
import com.jobradar.contracts.UuidV7;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating, listing, reading and deleting the user's conversations, and reading a run's trace. */
@Service
public class ConversationService {

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final AgentRunRepository runs;
    private final AgentStepRepository steps;
    private final ToolRegistry tools;
    private final Clock clock;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
            AgentRunRepository runs, AgentStepRepository steps, ToolRegistry tools, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.runs = runs;
        this.steps = steps;
        this.tools = tools;
        this.clock = clock;
    }

    @Transactional
    public ConversationView create(UUID userId, String title, String mode) {
        ConversationMode parsed;
        try {
            parsed = ConversationMode.parse(mode);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-mode", "Unknown conversation mode", e.getMessage());
        }
        return ConversationView.of(conversations.save(
                Conversation.start(UuidV7.next(), userId, title, parsed, clock.instant())));
    }

    /** Most recently active first; the cursor is the last row's {@code (updatedAt, id)}. */
    @Transactional(readOnly = true)
    public CursorPage<ConversationView> list(UUID userId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Instant afterUpdatedAt = null;
        UUID afterId = null;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = CursorPage.decode(cursor).split("\\|", 2);
            try {
                afterUpdatedAt = Instant.parse(parts[0]);
                afterId = UUID.fromString(parts[1]);
            } catch (DateTimeParseException | IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
            }
        }
        // One extra row tells whether there is a next page without a count query.
        List<Conversation> rows = conversations.page(userId, afterUpdatedAt, afterId, size + 1);
        List<ConversationView> items = rows.stream().limit(size).map(ConversationView::of).toList();
        String next = null;
        if (rows.size() > size) {
            ConversationView last = items.getLast();
            next = CursorPage.encode(last.updatedAt() + "|" + last.id());
        }
        return CursorPage.of(items, next);
    }

    @Transactional(readOnly = true)
    public ConversationDetailView get(UUID userId, UUID conversationId) {
        Conversation conversation = owned(userId, conversationId);
        return ConversationDetailView.of(ConversationView.of(conversation),
                fold(messages.findByConversation(conversationId)));
    }

    @Transactional
    public void delete(UUID userId, UUID conversationId) {
        conversations.delete(owned(userId, conversationId));
    }

    @Transactional(readOnly = true)
    public RunView run(UUID userId, UUID conversationId, UUID runId) {
        owned(userId, conversationId);
        return runs.findByIdAndConversationId(runId, conversationId)
                .map(run -> RunView.of(run, steps.findByRun(runId)))
                .orElseThrow(() -> ApiException.notFound("Run", runId));
    }

    public List<ToolView> tools() {
        return tools.all().stream().map(ToolView::of).toList();
    }

    private Conversation owned(UUID userId, UUID conversationId) {
        return conversations.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> ApiException.notFound("Conversation", conversationId));
    }

    /**
     * Shapes stored messages for the chat page: each tool result joins the call it answers, and the
     * assistant messages of one run (text, tool calls, the final answer) become one message, as they
     * appeared while streaming.
     */
    static List<MessageView> fold(List<Message> stored) {
        List<MessageView> views = new ArrayList<>();
        Builder current = null;
        for (Message m : stored) {
            if (m.role() == MessageRole.TOOL) {
                if (current != null && m.toolResult() != null) {
                    current.results.add(new ToolResultView(m.toolCallId(), m.toolName(), m.toolResult().ok(),
                            m.toolResult().summary(), m.toolResult().result()));
                }
                continue;
            }
            if (current != null && current.continuedBy(m)) {
                current.add(m);
                continue;
            }
            if (current != null) {
                views.add(current.build());
            }
            current = new Builder(m);
        }
        if (current != null) {
            views.add(current.build());
        }
        return views;
    }

    private static final class Builder {
        private final Message first;
        private final List<String> texts = new ArrayList<>();
        private final List<ToolCallView> calls = new ArrayList<>();
        private final List<ToolResultView> results = new ArrayList<>();

        private Builder(Message first) {
            this.first = first;
            add(first);
        }

        private boolean continuedBy(Message next) {
            return first.role() == MessageRole.ASSISTANT && next.role() == MessageRole.ASSISTANT
                    && first.runId() != null && first.runId().equals(next.runId());
        }

        private void add(Message m) {
            if (!m.content().isBlank()) {
                texts.add(m.content());
            }
            m.toolCalls().forEach(c -> calls.add(new ToolCallView(c.id(), c.name(), c.arguments())));
        }

        private MessageView build() {
            return new MessageView(first.id(), first.role().name().toLowerCase(Locale.ROOT), String.join("\n\n", texts),
                    List.copyOf(calls), List.copyOf(results), first.runId(), first.createdAt());
        }
    }
}
