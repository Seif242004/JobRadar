package com.jobradar.application.application.port;

import com.jobradar.application.domain.GmailLink;
import java.util.Optional;
import java.util.UUID;

public interface GmailLinkRepository {

    Optional<GmailLink> findById(UUID userId);

    boolean existsById(UUID userId);

    GmailLink save(GmailLink link);

    void deleteById(UUID userId);
}
