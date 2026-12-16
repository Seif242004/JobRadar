package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.TrackRepository;
import com.jobradar.profile.domain.Track;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaTrackRepository extends Repository<Track, UUID>, TrackRepository {}
