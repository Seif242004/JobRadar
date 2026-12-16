package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.Track;
import com.jobradar.profile.domain.TrackValues;
import java.util.List;
import java.util.UUID;

public record TrackView(UUID id, String name, List<String> roles, List<String> keywords, UUID baseCvId,
        boolean active) {

    public static TrackView of(Track track) {
        TrackValues v = track.values();
        return new TrackView(track.id(), v.name(), v.roles(), v.keywords(), v.baseCvId(), v.active());
    }
}
