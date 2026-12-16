package com.jobradar.notification.infra.persistence;

import com.jobradar.notification.application.port.TelegramBindingRepository;
import com.jobradar.notification.domain.TelegramBinding;
import java.time.Instant;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface JpaTelegramBindingRepository extends Repository<TelegramBinding, String>, TelegramBindingRepository {

    @Override
    @Modifying
    @Query("delete from TelegramBinding b where b.expiresAt < :cutoff")
    int deleteExpiredBefore(Instant cutoff);
}
