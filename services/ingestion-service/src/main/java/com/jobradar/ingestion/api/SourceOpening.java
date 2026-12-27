package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.SourceService;
import com.jobradar.starter.web.OpeningPart;
import java.util.Map;
import org.springframework.stereotype.Component;

/** {@code GET /sources} as part of opening the app. */
@Component
class SourceOpening implements OpeningPart {

    private final SourceService sources;

    SourceOpening(SourceService sources) {
        this.sources = sources;
    }

    @Override
    public String name() {
        return "sources";
    }

    @Override
    public Map<String, Object> read(Request request) {
        return Map.of("sources", SourceController.items(sources));
    }
}
