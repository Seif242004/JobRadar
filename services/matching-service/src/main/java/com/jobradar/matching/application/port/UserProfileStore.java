package com.jobradar.matching.application.port;

import com.jobradar.matching.domain.UserMatchingProfile;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code user_matching_profile}: the users matching scores for, refreshed on profile.changed. */
public interface UserProfileStore {

    void upsert(UserMatchingProfile profile, Instant now);

    Optional<UserMatchingProfile> find(UUID userId);

    /** The user's profile as of its last sync, locked until the transaction ends. Empty before the first one. */
    Optional<UserMatchingProfile> findForUpdate(UUID userId);

    /** Every active user; new postings are scored against each of them. */
    List<UserMatchingProfile> findAll();

    /** Users whose matches were last checked under an older version of the eligibility rules, or never. */
    List<UserMatchingProfile> checkedUnderOlderRules(int version);

    void markChecked(UUID userId, int version);

    void delete(UUID userId);
}
