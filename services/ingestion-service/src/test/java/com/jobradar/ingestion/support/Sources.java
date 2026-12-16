package com.jobradar.ingestion.support;

import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.Map;

/** Source definitions for tests. */
public final class Sources {

    private Sources() {}

    public static SourceDefinition board(String type, String token, String companyName) {
        return new SourceDefinition(type + ":" + token, type,
                new SourceConfig(Map.of("boardToken", token, "companyName", companyName)), true, "PT1H", 0, null, null);
    }

    public static SourceDefinition of(String key, String type, Map<String, Object> config) {
        return new SourceDefinition(key, type, new SourceConfig(config), true, "PT1H", 0, null, null);
    }
}
