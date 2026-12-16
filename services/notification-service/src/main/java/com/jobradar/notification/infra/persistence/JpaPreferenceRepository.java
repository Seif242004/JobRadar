package com.jobradar.notification.infra.persistence;

import com.jobradar.notification.application.port.PreferenceRepository;
import com.jobradar.notification.domain.NotificationPreference;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaPreferenceRepository extends Repository<NotificationPreference, UUID>, PreferenceRepository {}
