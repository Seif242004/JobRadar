package com.jobradar.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConversationTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void theFirstUserMessageNamesAnUntitledConversation() {
        Conversation c = Conversation.start(UUID.randomUUID(), UUID.randomUUID(), null, null, NOW);
        assertThat(c.untitled()).isTrue();
        assertThat(c.mode()).isEqualTo(ConversationMode.GENERAL);

        c.onUserMessage("  Any   hot backend\njobs in Cairo this week? " + "x".repeat(100), NOW.plusSeconds(1));

        assertThat(c.title()).startsWith("Any hot backend jobs in Cairo this week?").hasSize(60);
        assertThat(c.updatedAt()).isEqualTo(NOW.plusSeconds(1));

        c.onUserMessage("Something else", NOW.plusSeconds(2));
        assertThat(c.title()).startsWith("Any hot backend");
    }

    @Test
    void anExplicitTitleIsKept() {
        Conversation c = Conversation.start(UUID.randomUUID(), UUID.randomUUID(), "CV interview",
                ConversationMode.CV_BUILDER, NOW);

        c.onUserMessage("I studied at GUC", NOW);

        assertThat(c.title()).isEqualTo("CV interview");
    }

    @Test
    void modesParseLeniently() {
        assertThat(ConversationMode.parse(null)).isEqualTo(ConversationMode.GENERAL);
        assertThat(ConversationMode.parse("DEFAULT")).isEqualTo(ConversationMode.GENERAL);
        assertThat(ConversationMode.parse("cv-builder")).isEqualTo(ConversationMode.CV_BUILDER);
        assertThatThrownBy(() -> ConversationMode.parse("sales")).hasMessageContaining("GENERAL or CV_BUILDER");
    }
}
