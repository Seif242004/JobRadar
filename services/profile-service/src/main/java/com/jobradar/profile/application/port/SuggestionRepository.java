package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.BulletSuggestion;
import com.jobradar.profile.domain.SuggestionStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SuggestionRepository {

    Optional<BulletSuggestion> findByIdAndUserId(UUID id, UUID userId);

    List<BulletSuggestion> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<BulletSuggestion> findByUserIdAndStatusOrderByCreatedAtDesc(UUID userId, SuggestionStatus status);

    BulletSuggestion save(BulletSuggestion suggestion);
}
