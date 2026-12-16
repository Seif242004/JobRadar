package com.jobradar.agent.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.jobradar.agent.domain.Conversation;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.testing.InMemoryStore;
import com.jobradar.starter.events.IdempotentConsumer;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserDataEraserTest {

    private final InMemoryStore store = new InMemoryStore();
    private final IdempotentConsumer idempotency = mock(IdempotentConsumer.class);
    private final UserDataEraser eraser = new UserDataEraser(store.conversations, idempotency);

    @Test
    void erasesOnlyTheDeletedUsersConversationsAndOnlyOnce() {
        UUID gone = UUID.randomUUID();
        UUID stays = UUID.randomUUID();
        store.conversations.save(Conversation.start(UUID.randomUUID(), gone, null, ConversationMode.GENERAL, Instant.now()));
        store.conversations.save(Conversation.start(UUID.randomUUID(), stays, null, ConversationMode.GENERAL, Instant.now()));
        UUID event = UUID.randomUUID();
        given(idempotency.firstDelivery(event)).willReturn(true, false);

        eraser.onUserDeleted(event, gone);
        store.conversations.save(Conversation.start(UUID.randomUUID(), gone, null, ConversationMode.GENERAL, Instant.now()));
        eraser.onUserDeleted(event, gone); // a redelivery changes nothing

        assertThat(store.conversationRows.values()).extracting(Conversation::userId).containsExactlyInAnyOrder(stays, gone);
    }
}
