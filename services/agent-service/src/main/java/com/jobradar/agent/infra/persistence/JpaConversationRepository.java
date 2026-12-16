package com.jobradar.agent.infra.persistence;

import com.jobradar.agent.application.port.ConversationRepository;
import com.jobradar.agent.domain.Conversation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class JpaConversationRepository implements ConversationRepository {

    private final SpringDataConversations jpa;
    private final EntityManager em;

    JpaConversationRepository(SpringDataConversations jpa, EntityManager em) {
        this.jpa = jpa;
        this.em = em;
    }

    @Override
    public Conversation save(Conversation conversation) {
        return jpa.save(conversation);
    }

    @Override
    public Optional<Conversation> findByIdAndUserId(UUID id, UUID userId) {
        return jpa.findByIdAndUserId(id, userId);
    }

    @Override
    public List<Conversation> page(UUID userId, Instant afterUpdatedAt, UUID afterId, int limit) {
        // Keyset pagination on (updated_at desc, id desc), served by conversation_user_updated_idx.
        TypedQuery<Conversation> query;
        if (afterUpdatedAt == null || afterId == null) {
            query = em.createQuery("""
                    select c from Conversation c where c.userId = :userId
                    order by c.updatedAt desc, c.id desc""", Conversation.class);
        } else {
            query = em.createQuery("""
                    select c from Conversation c where c.userId = :userId
                      and (c.updatedAt < :updatedAt or (c.updatedAt = :updatedAt and c.id < :id))
                    order by c.updatedAt desc, c.id desc""", Conversation.class)
                    .setParameter("updatedAt", afterUpdatedAt)
                    .setParameter("id", afterId);
        }
        return query.setParameter("userId", userId).setMaxResults(limit).getResultList();
    }

    @Override
    public void delete(Conversation conversation) {
        jpa.delete(conversation);
        // Flush now so the database cascade runs inside this transaction, before anything reads again.
        jpa.flush();
    }

    @Override
    public int deleteByUserId(UUID userId) {
        return jpa.deleteAllOfUser(userId);
    }
}
