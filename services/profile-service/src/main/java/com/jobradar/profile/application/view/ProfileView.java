package com.jobradar.profile.application.view;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The full profile as matching, tailoring, the agent and the web app read it
 * (docs/v2/16-internal-apis.md). The internal variant carries only active bullets.
 */
public record ProfileView(
        UUID userId,
        HeaderView header,
        PreferencesView preferences,
        List<BulletView> bullets,
        List<BaseCvView> baseCvs,
        List<TrackView> tracks,
        List<WatchlistView> watchlist,
        Instant updatedAt) {}
