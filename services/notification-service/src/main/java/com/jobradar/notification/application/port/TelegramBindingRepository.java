package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.TelegramBinding;
import java.time.Instant;
import java.util.Optional;

public interface TelegramBindingRepository {

    Optional<TelegramBinding> findById(String codeHash);

    TelegramBinding save(TelegramBinding binding);

    int deleteExpiredBefore(Instant cutoff);
}
