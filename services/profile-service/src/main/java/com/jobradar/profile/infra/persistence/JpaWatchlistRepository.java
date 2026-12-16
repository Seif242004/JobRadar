package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.WatchlistRepository;
import com.jobradar.profile.domain.WatchlistEntry;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaWatchlistRepository extends Repository<WatchlistEntry, UUID>, WatchlistRepository {}
