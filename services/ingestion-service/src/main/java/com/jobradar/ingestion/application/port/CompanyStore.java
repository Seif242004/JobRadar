package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.AtsBoard;
import java.util.UUID;

/** The {@code company} table: one row per normalised employer name. */
public interface CompanyStore {

    /**
     * The company's ID, creating the row when it is new. A known ATS board is recorded when the row
     * has none yet, so the catalog learns which ATS each employer uses from the boards it polls.
     */
    UUID upsert(String name, String normalizedName, AtsBoard ats);
}
