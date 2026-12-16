package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.SuggestionRepository;
import com.jobradar.profile.domain.BulletSuggestion;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaSuggestionRepository extends Repository<BulletSuggestion, UUID>, SuggestionRepository {}
