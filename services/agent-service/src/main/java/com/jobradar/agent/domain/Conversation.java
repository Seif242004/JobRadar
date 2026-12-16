package com.jobradar.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A chat between one user and the copilot. Messages and runs reference it and go when it goes. */
@Entity
@Table(name = "conversation")
public class Conversation {

    public static final int MAX_TITLE_LENGTH = 120;
    static final String UNTITLED = "New conversation";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ConversationMode mode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Conversation() {}

    public static Conversation start(UUID id, UUID userId, String title, ConversationMode mode, Instant now) {
        Conversation c = new Conversation();
        c.id = Objects.requireNonNull(id, "id");
        c.userId = Objects.requireNonNull(userId, "userId");
        c.title = title == null || title.isBlank() ? UNTITLED : Texts.truncate(title.strip(), MAX_TITLE_LENGTH);
        c.mode = mode == null ? ConversationMode.GENERAL : mode;
        c.createdAt = now;
        c.updatedAt = now;
        return c;
    }

    /** True while the user has not named the conversation and no message has given it a name. */
    public boolean untitled() {
        return UNTITLED.equals(title);
    }

    /** The first user message names an untitled conversation, as chat apps do. */
    public void onUserMessage(String content, Instant now) {
        if (untitled() && content != null && !content.isBlank()) {
            title = Texts.truncate(content.strip().replaceAll("\\s+", " "), 60);
        }
        updatedAt = now;
    }

    public void touch(Instant now) {
        updatedAt = now;
    }

    public boolean ownedBy(UUID user) {
        return userId.equals(user);
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public String title() {
        return title;
    }

    public ConversationMode mode() {
        return mode;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
