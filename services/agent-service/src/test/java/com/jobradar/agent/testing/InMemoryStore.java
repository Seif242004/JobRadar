package com.jobradar.agent.testing;

import com.jobradar.agent.application.port.AgentRunRepository;
import com.jobradar.agent.application.port.AgentStepRepository;
import com.jobradar.agent.application.port.ConversationRepository;
import com.jobradar.agent.application.port.MessageRepository;
import com.jobradar.agent.domain.AgentRun;
import com.jobradar.agent.domain.AgentStep;
import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.Message;
import com.jobradar.agent.domain.MessageRole;
import com.jobradar.agent.domain.RunStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The four repositories over plain collections, for application tests that need real reads after writes
 * without a database. Deleting a conversation removes its messages, runs and steps, as the foreign keys do.
 */
public final class InMemoryStore {

    public final Map<UUID, Conversation> conversationRows = new ConcurrentHashMap<>();
    public final List<Message> messageRows = new CopyOnWriteArrayList<>();
    public final Map<UUID, AgentRun> runRows = new ConcurrentHashMap<>();
    public final List<AgentStep> stepRows = new CopyOnWriteArrayList<>();

    public final ConversationRepository conversations = new ConversationRepository() {
        @Override
        public Conversation save(Conversation conversation) {
            conversationRows.put(conversation.id(), conversation);
            return conversation;
        }

        @Override
        public Optional<Conversation> findByIdAndUserId(UUID id, UUID userId) {
            return Optional.ofNullable(conversationRows.get(id)).filter(c -> c.userId().equals(userId));
        }

        @Override
        public List<Conversation> page(UUID userId, Instant afterUpdatedAt, UUID afterId, int limit) {
            Comparator<Conversation> newestFirst = Comparator.comparing(Conversation::updatedAt)
                    .thenComparing(Conversation::id).reversed();
            return conversationRows.values().stream()
                    .filter(c -> c.userId().equals(userId))
                    .filter(c -> afterUpdatedAt == null || c.updatedAt().isBefore(afterUpdatedAt)
                            || (c.updatedAt().equals(afterUpdatedAt) && c.id().compareTo(afterId) < 0))
                    .sorted(newestFirst)
                    .limit(limit)
                    .toList();
        }

        @Override
        public void delete(Conversation conversation) {
            erase(conversation.id());
        }

        @Override
        public int deleteByUserId(UUID userId) {
            List<UUID> ids = conversationRows.values().stream().filter(c -> c.userId().equals(userId))
                    .map(Conversation::id).toList();
            ids.forEach(InMemoryStore.this::erase);
            return ids.size();
        }
    };

    public final MessageRepository messages = new MessageRepository() {
        @Override
        public Message save(Message message) {
            messageRows.add(message);
            return message;
        }

        @Override
        public List<Message> saveAll(Iterable<Message> all) {
            List<Message> saved = new ArrayList<>();
            all.forEach(m -> saved.add(save(m)));
            return saved;
        }

        @Override
        public List<Message> findByConversation(UUID conversationId) {
            return messageRows.stream().filter(m -> m.conversationId().equals(conversationId)).toList();
        }

        @Override
        public long countUserMessagesSince(UUID userId, Instant since) {
            return messageRows.stream()
                    .filter(m -> m.role() == MessageRole.USER && !m.createdAt().isBefore(since))
                    .filter(m -> {
                        Conversation c = conversationRows.get(m.conversationId());
                        return c != null && c.userId().equals(userId);
                    })
                    .count();
        }
    };

    public final AgentRunRepository runs = new AgentRunRepository() {
        @Override
        public AgentRun save(AgentRun run) {
            runRows.put(run.id(), run);
            return run;
        }

        @Override
        public Optional<AgentRun> findById(UUID id) {
            return Optional.ofNullable(runRows.get(id));
        }

        @Override
        public Optional<AgentRun> findByIdAndConversationId(UUID id, UUID conversationId) {
            return findById(id).filter(r -> r.conversationId().equals(conversationId));
        }

        @Override
        public List<AgentRun> findRunning(UUID conversationId) {
            return runRows.values().stream()
                    .filter(r -> r.conversationId().equals(conversationId) && r.status() == RunStatus.RUNNING)
                    .toList();
        }
    };

    public final AgentStepRepository steps = new AgentStepRepository() {
        @Override
        public AgentStep save(AgentStep step) {
            stepRows.add(step);
            return step;
        }

        @Override
        public List<AgentStep> findByRun(UUID runId) {
            return stepRows.stream().filter(s -> s.runId().equals(runId))
                    .sorted(Comparator.comparingInt(AgentStep::idx)).toList();
        }
    };

    private void erase(UUID conversationId) {
        conversationRows.remove(conversationId);
        messageRows.removeIf(m -> m.conversationId().equals(conversationId));
        List<UUID> runIds = runRows.values().stream().filter(r -> r.conversationId().equals(conversationId))
                .map(AgentRun::id).toList();
        runIds.forEach(runRows::remove);
        stepRows.removeIf(s -> runIds.contains(s.runId()));
    }
}
