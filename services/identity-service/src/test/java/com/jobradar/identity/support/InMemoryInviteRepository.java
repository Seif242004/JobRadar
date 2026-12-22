package com.jobradar.identity.support;

import com.jobradar.identity.application.port.InviteRepository;
import com.jobradar.identity.domain.Invite;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class InMemoryInviteRepository implements InviteRepository {

    private final Map<String, Invite> rows = new LinkedHashMap<>();

    @Override
    public Invite save(Invite invite) {
        rows.put(invite.code(), invite);
        return invite;
    }

    @Override
    public Optional<Invite> findByCodeForUpdate(String code) {
        return Optional.ofNullable(rows.get(code));
    }

    @Override
    public boolean existsByCode(String code) {
        return rows.containsKey(code);
    }

    @Override
    public void delete(Invite invite) {
        rows.remove(invite.code());
    }

    @Override
    public List<Invite> findPage(Instant cursorCreatedAt, String cursorCode, int limit) {
        Comparator<Invite> newestFirst = Comparator.comparing(Invite::createdAt).thenComparing(Invite::code).reversed();
        return rows.values().stream()
                .filter(i -> cursorCreatedAt == null
                        || i.createdAt().isBefore(cursorCreatedAt)
                        || (i.createdAt().equals(cursorCreatedAt) && i.code().compareTo(cursorCode) < 0))
                .sorted(newestFirst)
                .limit(limit)
                .toList();
    }
}
