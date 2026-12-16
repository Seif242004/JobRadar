package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.NotificationPreference;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PreferenceRepository {

    Optional<NotificationPreference> findById(UUID userId);

    List<NotificationPreference> findByDigestEnabledTrue();

    NotificationPreference save(NotificationPreference preference);
}
