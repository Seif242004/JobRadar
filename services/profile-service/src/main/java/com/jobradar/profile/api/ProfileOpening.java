package com.jobradar.profile.api;

import com.jobradar.profile.application.ProfileQueryService;
import com.jobradar.starter.web.OpeningPart;
import java.util.Map;
import org.springframework.stereotype.Component;

/** {@code GET /profiles/me} as part of opening the app. */
@Component
class ProfileOpening implements OpeningPart {

    private final ProfileQueryService queries;

    ProfileOpening(ProfileQueryService queries) {
        this.queries = queries;
    }

    @Override
    public String name() {
        return "profile";
    }

    @Override
    public Map<String, Object> read(Request request) {
        return Map.of("profile", queries.forOwner(request.userId()));
    }
}
