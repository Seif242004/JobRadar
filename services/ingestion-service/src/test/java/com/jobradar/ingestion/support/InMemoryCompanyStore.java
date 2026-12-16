package com.jobradar.ingestion.support;

import com.jobradar.ingestion.application.port.CompanyStore;
import com.jobradar.ingestion.domain.AtsBoard;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class InMemoryCompanyStore implements CompanyStore {

    public final Map<String, UUID> ids = new HashMap<>();
    public final Map<String, AtsBoard> ats = new HashMap<>();

    @Override
    public UUID upsert(String name, String normalizedName, AtsBoard board) {
        if (board != null) {
            ats.putIfAbsent(normalizedName, board);
        }
        return ids.computeIfAbsent(normalizedName, k -> UUID.randomUUID());
    }
}
