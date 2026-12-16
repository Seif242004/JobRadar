package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.domain.Preferences;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaPreferencesRepository extends Repository<Preferences, UUID>, PreferencesRepository {}
