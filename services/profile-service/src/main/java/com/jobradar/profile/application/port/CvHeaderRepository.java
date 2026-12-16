package com.jobradar.profile.application.port;

import com.jobradar.profile.domain.CvHeader;
import java.util.Optional;
import java.util.UUID;

public interface CvHeaderRepository {

    Optional<CvHeader> findById(UUID userId);
}
