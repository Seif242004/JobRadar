package com.jobradar.notification.application.port;

import com.jobradar.notification.domain.PostingInfo;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Posting titles for message texts. Events are thin, so the text is fetched; a failure is not fatal,
 * the message then says "a new posting".
 */
public interface PostingLookup {

    Optional<PostingInfo> find(UUID postingId);

    Map<UUID, PostingInfo> findAll(Collection<UUID> postingIds);
}
