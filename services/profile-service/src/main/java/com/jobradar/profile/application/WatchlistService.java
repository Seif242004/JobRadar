package com.jobradar.profile.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.WatchlistRepository;
import com.jobradar.profile.application.view.WatchlistView;
import com.jobradar.profile.domain.WatchlistEntry;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Companies the user follows. Matching boosts them, so a change is announced as {@code PREFERENCES}. */
@Service
public class WatchlistService {

    private final WatchlistRepository watchlist;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public WatchlistService(WatchlistRepository watchlist, ProfileProvisioningService provisioning,
            ProfileChanges changes, Clock clock) {
        this.watchlist = watchlist;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<WatchlistView> list(UUID userId) {
        return watchlist.findByUserIdOrderByCompanyNameAsc(userId).stream().map(WatchlistView::of).toList();
    }

    @Transactional
    public WatchlistView add(UUID userId, String companyName, String careersUrl, String notes) {
        provisioning.ensureProfile(userId);
        requireNew(userId, companyName);
        WatchlistEntry entry = watchlist.save(
                WatchlistEntry.create(UuidV7.next(clock), userId, companyName, careersUrl, notes, clock.instant()));
        changes.record(userId, ProfileSection.PREFERENCES);
        return WatchlistView.of(entry);
    }

    @Transactional
    public WatchlistView update(UUID userId, UUID id, String companyName, String careersUrl, String notes) {
        WatchlistEntry entry = owned(userId, id);
        if (!entry.companyName().equalsIgnoreCase(companyName.strip())) {
            requireNew(userId, companyName);
        }
        entry.update(companyName, careersUrl, notes, clock.instant());
        changes.record(userId, ProfileSection.PREFERENCES);
        return WatchlistView.of(entry);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        watchlist.delete(owned(userId, id));
        changes.record(userId, ProfileSection.PREFERENCES);
    }

    private WatchlistEntry owned(UUID userId, UUID id) {
        return watchlist.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Watchlist entry", id));
    }

    private void requireNew(UUID userId, String companyName) {
        if (watchlist.existsByUserIdAndCompanyNameIgnoreCase(userId, companyName.strip())) {
            throw ApiException.conflict("already-watched", "Company already on the watchlist",
                    companyName.strip() + " is already on your watchlist");
        }
    }
}
