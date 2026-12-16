package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.ProfileRepository;
import com.jobradar.profile.domain.Profile;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * Spring Data implements the application's port directly: this interface adds nothing but the
 * {@link Repository} marker, so the application layer never sees Spring Data types.
 */
interface JpaProfileRepository extends Repository<Profile, UUID>, ProfileRepository {}
