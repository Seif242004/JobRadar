package com.jobradar.identity.support;

import com.jobradar.identity.application.port.UserRepository;
import com.jobradar.identity.domain.AppUser;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class InMemoryUserRepository implements UserRepository {

    private final Map<UUID, AppUser> rows = new LinkedHashMap<>();

    @Override
    public AppUser save(AppUser user) {
        rows.put(user.id(), user);
        return user;
    }

    @Override
    public Optional<AppUser> findById(UUID id) {
        return Optional.ofNullable(rows.get(id));
    }

    @Override
    public Optional<AppUser> findByEmail(String email) {
        return rows.values().stream().filter(u -> u.email().equals(email)).findFirst();
    }

    @Override
    public boolean existsByEmail(String email) {
        return findByEmail(email).isPresent();
    }

    @Override
    public long count() {
        return rows.size();
    }

    @Override
    public List<AppUser> findDeletedSince(Instant since) {
        return rows.values().stream()
                .filter(u -> u.deletedAt() != null && !u.deletedAt().isBefore(since))
                .sorted(Comparator.comparing(AppUser::deletedAt))
                .toList();
    }
}
