package com.jobradar.identity.support;

import com.jobradar.identity.application.port.RefreshTokenRepository;
import com.jobradar.identity.domain.RefreshToken;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Mirrors the JPA repository, including bulk revocation that writes {@code revoked_at} directly. */
public class InMemoryRefreshTokenRepository implements RefreshTokenRepository {

    private final Map<UUID, RefreshToken> rows = new LinkedHashMap<>();

    @Override
    public RefreshToken save(RefreshToken token) {
        rows.put(token.id(), token);
        return token;
    }

    @Override
    public Optional<RefreshToken> findByTokenHash(String tokenHash) {
        return rows.values().stream().filter(t -> t.tokenHash().equals(tokenHash)).findFirst();
    }

    @Override
    public Optional<RefreshToken> findByTokenHashForUpdate(String tokenHash) {
        return findByTokenHash(tokenHash);
    }

    @Override
    public int revokeFamily(UUID familyId, Instant now) {
        return revokeWhere(t -> t.familyId().equals(familyId), now);
    }

    @Override
    public int revokeAllForUser(UUID userId, Instant now) {
        return revokeWhere(t -> t.userId().equals(userId), now);
    }

    @Override
    public int deleteExpiredBefore(Instant cutoff) {
        int before = rows.size();
        rows.values().removeIf(t -> t.expiresAt().isBefore(cutoff));
        return before - rows.size();
    }

    public List<RefreshToken> all() {
        return new ArrayList<>(rows.values());
    }

    public List<RefreshToken> family(UUID familyId) {
        return rows.values().stream().filter(t -> t.familyId().equals(familyId)).toList();
    }

    private int revokeWhere(java.util.function.Predicate<RefreshToken> filter, Instant now) {
        int count = 0;
        for (RefreshToken token : rows.values()) {
            if (filter.test(token) && token.revokedAt() == null) {
                setRevokedAt(token, now);
                count++;
            }
        }
        return count;
    }

    // Like the SQL update, this bypasses the entity's methods.
    private static void setRevokedAt(RefreshToken token, Instant now) {
        try {
            Field field = RefreshToken.class.getDeclaredField("revokedAt");
            field.setAccessible(true);
            field.set(token, now);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
