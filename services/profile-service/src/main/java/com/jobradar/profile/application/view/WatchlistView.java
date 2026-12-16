package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.WatchlistEntry;
import java.util.UUID;

public record WatchlistView(UUID id, String companyName, String careersUrl, String notes) {

    public static WatchlistView of(WatchlistEntry e) {
        return new WatchlistView(e.id(), e.companyName(), e.careersUrl(), e.notes());
    }
}
