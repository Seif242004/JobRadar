package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.ChannelKind;
import com.jobradar.notification.domain.ChannelSubscription;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository {

    List<ChannelSubscription> findByUserIdOrderByCreatedAtAsc(UUID userId);

    List<ChannelSubscription> findByUserIdAndEnabledTrue(UUID userId);

    Optional<ChannelSubscription> findByIdAndUserId(UUID id, UUID userId);

    Optional<ChannelSubscription> findByUserIdAndKindAndTarget(UUID userId, ChannelKind kind, String target);

    boolean existsByUserIdAndKind(UUID userId, ChannelKind kind);

    ChannelSubscription save(ChannelSubscription subscription);

    void delete(ChannelSubscription subscription);
}
